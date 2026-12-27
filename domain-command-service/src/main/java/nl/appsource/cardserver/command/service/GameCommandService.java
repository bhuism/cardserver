package nl.appsource.cardserver.command.service;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.CreateGameRequest;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.contracts.util.ContractUtils;
import nl.appsource.cardserver.contracts.util.GameVisibilitySanitizer;
import nl.appsource.cardserver.contracts.util.IdType;
import nl.appsource.cardserver.documents.entity.Game;
import nl.appsource.cardserver.documents.mapper.GameDocumentMapper;
import nl.appsource.cardserver.documents.repository.GameRepository;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.security.AuthorizationPredicates;
import nl.appsource.cardserver.webflux.BadRequestException;
import nl.appsource.cardserver.webflux.ForbiddenException;
import nl.appsource.cardserver.webflux.NotFoundException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;

@Slf4j
@Service
public class GameCommandService {

    private static final Random RANDOM = new SecureRandom();
    private static final Duration DB_TIMEOUT = Duration.ofSeconds(5);

    private final GameRepository gameRepository;
    private final UserRepository userRepository;
    private final CommandStreamPublisher streamPublisher;

    public GameCommandService(
        final GameRepository gameRepository,
        final UserRepository userRepository,
        final CommandStreamPublisher streamPublisher
    ) {
        this.gameRepository = gameRepository;
        this.userRepository = userRepository;
        this.streamPublisher = streamPublisher;
    }

    public Mono<GameDto> createGame(final String playerId, final CreateGameRequest request) {
        if (request.players() == null || request.players().size() != 4) {
            return Mono.error(new BadRequestException("A game requires exactly 4 players"));
        }
        if (new HashSet<>(request.players()).size() != 4 || request.players().stream().anyMatch(p -> p == null || p.isBlank())) {
            return Mono.error(new BadRequestException("A game requires 4 distinct non-blank players"));
        }
        if (!request.players().contains(playerId)) {
            return Mono.error(new ForbiddenException("Creator must be one of the 4 seated players"));
        }
        return userRepository.findById(playerId)
            .timeout(DB_TIMEOUT)
            .map(user -> buildNewGame(
                playerId,
                request.players(),
                user.getGameVariant() == null ? GameVariant.ROTTERDAMS : user.getGameVariant(),
                user.getAiRisc() == null ? AiRisc.MEDIUM : user.getAiRisc(),
                null,
                RANDOM.nextInt(4)
            ))
            .switchIfEmpty(Mono.fromSupplier(() -> buildNewGame(
                playerId,
                request.players(),
                GameVariant.ROTTERDAMS,
                AiRisc.MEDIUM,
                null,
                RANDOM.nextInt(4)
            )))
            .flatMap(game -> gameRepository.save(game).timeout(DB_TIMEOUT))
            .doOnSuccess(saved -> log.info("Created game {} by player {} with players {}", saved.getId(), playerId, saved.getPlayers()))
            .map(GameDocumentMapper::toDto)
            .map(dto -> GameVisibilitySanitizer.sanitize(dto, playerId));
    }

    public Mono<Void> deleteGame(final String playerId, final String gameId) {
        return gameRepository.findById(gameId)
            .timeout(DB_TIMEOUT)
            .switchIfEmpty(Mono.error(new NotFoundException("Game not found: " + gameId)))
            .flatMap(game -> {
                if (!AuthorizationPredicates.isCreator(playerId, game.getCreator())) {
                    return Mono.error(new ForbiddenException("Only the game creator can delete this game"));
                }
                return gameRepository.deleteById(gameId)
                    .timeout(DB_TIMEOUT)
                    .doOnSuccess(unused -> log.info("Deleted game {} by player {}", gameId, playerId));
            });
    }

    public Mono<Void> submitGameEvent(final String playerId, final String gameId, final GameEventCommand request) {
        log.info(
            "Received game event command: gameId={}, playerId={}, eventType={}, card={}, say={}, uuid={}, executionTime={}",
            gameId,
            playerId,
            request.eventType(),
            request.card(),
            request.say(),
            request.uuid(),
            request.executionTime()
        );
        return gameRepository.findById(gameId)
            .timeout(DB_TIMEOUT)
            .switchIfEmpty(Mono.defer(() -> {
                log.info("Rejecting game event command: game {} not found (playerId={})", gameId, playerId);
                return Mono.error(new NotFoundException("Game not found: " + gameId));
            }))
            .flatMap(game -> {
                if (game.getPlayers() == null || !game.getPlayers().contains(playerId)) {
                    log.info(
                        "Rejecting game event command: player {} is not seated in game {} (players={}, creator={})",
                        playerId,
                        gameId,
                        game.getPlayers(),
                        game.getCreator()
                    );
                    return Mono.error(new ForbiddenException("Player is not seated in game: " + gameId));
                }
                final GameEventCommand sanitized = new GameEventCommand(
                    request.uuid(),
                    gameId,
                    playerId,
                    request.eventType(),
                    request.card(),
                    request.say(),
                    request.executionTime()
                );
                return streamPublisher.publishGameEvent(sanitized).then();
            });
    }

    public Game buildNewGame(
        final String creatorId,
        final List<String> players,
        final GameVariant variant,
        final AiRisc aiRisc,
        final String boomId,
        final int dealer
    ) {
        final Game game = new Game();
        game.setId(ContractUtils.idGen(IdType.GAME, 16));
        game.setCreator(creatorId);
        game.setCreated(Instant.now());
        game.setUpdated(Instant.now());
        game.setPlayers(new ArrayList<>(players));
        game.setDealer(dealer);
        game.setTrump(Suit.values()[RANDOM.nextInt(Suit.values().length)]);
        game.setGameVariant(variant);
        game.setAiRisc(aiRisc);
        game.setBoomId(boomId);
        game.setDealCounter(0);
        game.setLastTrickOpen(false);
        game.setSay(new HashMap<>());
        game.setTurns(new ArrayList<>());
        game.setRoemGeklopt(new HashSet<>());
        game.setPlayerCard(dealCards());
        return game;
    }

    private Map<Card, Integer> dealCards() {
        final List<Card> deck = new ArrayList<>(Arrays.asList(Card.values()));
        Collections.shuffle(deck, RANDOM);
        final Map<Card, Integer> dealt = new HashMap<>(32);
        for (int i = 0; i < deck.size(); i++) {
            dealt.put(deck.get(i), i % 4);
        }
        return dealt;
    }
}
