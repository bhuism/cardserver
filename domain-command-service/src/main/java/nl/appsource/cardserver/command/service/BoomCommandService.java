package nl.appsource.cardserver.command.service;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.CreateBoomRequest;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.util.ContractUtils;
import nl.appsource.cardserver.contracts.util.GameVisibilitySanitizer;
import nl.appsource.cardserver.contracts.util.IdType;
import nl.appsource.cardserver.documents.entity.Boom;
import nl.appsource.cardserver.documents.entity.Game;
import nl.appsource.cardserver.documents.mapper.BoomDocumentMapper;
import nl.appsource.cardserver.documents.mapper.GameDocumentMapper;
import nl.appsource.cardserver.documents.repository.BoomRepository;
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
import java.util.HashSet;
import java.util.Random;

@Slf4j
@Service
public class BoomCommandService {

    private static final int MAX_GAMES_PER_BOOM = 16;
    private static final Random RANDOM = new SecureRandom();
    private static final Duration DB_TIMEOUT = Duration.ofSeconds(5);

    private final BoomRepository boomRepository;
    private final GameRepository gameRepository;
    private final UserRepository userRepository;
    private final GameCommandService gameCommandService;

    public BoomCommandService(
        final BoomRepository boomRepository,
        final GameRepository gameRepository,
        final UserRepository userRepository,
        final GameCommandService gameCommandService
    ) {
        this.boomRepository = boomRepository;
        this.gameRepository = gameRepository;
        this.userRepository = userRepository;
        this.gameCommandService = gameCommandService;
    }

    public Mono<BoomDto> createBoom(final String playerId, final CreateBoomRequest request) {
        if (request.players() == null || request.players().size() != 4) {
            return Mono.error(new BadRequestException("A boom requires exactly 4 players"));
        }
        if (new HashSet<>(request.players()).size() != 4 || request.players().stream().anyMatch(p -> p == null || p.isBlank())) {
            return Mono.error(new BadRequestException("A boom requires 4 distinct non-blank players"));
        }
        if (!request.players().contains(playerId)) {
            return Mono.error(new ForbiddenException("Creator must be one of the 4 seated players"));
        }
        return userRepository.findById(playerId)
            .timeout(DB_TIMEOUT)
            .map(user -> buildNewBoom(
                playerId,
                request,
                user.getGameVariant() == null ? GameVariant.ROTTERDAMS : user.getGameVariant(),
                user.getAiRisc() == null ? AiRisc.MEDIUM : user.getAiRisc()
            ))
            .switchIfEmpty(Mono.fromSupplier(() -> buildNewBoom(
                playerId,
                request,
                GameVariant.ROTTERDAMS,
                AiRisc.MEDIUM
            )))
            .flatMap(boom -> boomRepository.save(boom).timeout(DB_TIMEOUT))
            .map(BoomDocumentMapper::toDto);
    }

    public Mono<GameDto> playBoom(final String playerId, final String boomId) {
        return boomRepository.findById(boomId)
            .timeout(DB_TIMEOUT)
            .switchIfEmpty(Mono.error(new NotFoundException("Boom not found: " + boomId)))
            .flatMap(boom -> {
                if (!AuthorizationPredicates.isPlayerInGame(playerId, boom.getPlayers(), boom.getCreator())) {
                    return Mono.error(new ForbiddenException("Player is not part of boom: " + boomId));
                }
                if (boom.getGames().size() >= MAX_GAMES_PER_BOOM) {
                    return Mono.error(new BadRequestException("Boom already has 16 games"));
                }
                final int nextDealer = (boom.getDealer() + boom.getGames().size()) % 4;
                final Game game = gameCommandService.buildNewGame(
                    playerId,
                    boom.getPlayers(),
                    boom.getGameVariant(),
                    boom.getAiRisc(),
                    boom.getId(),
                    nextDealer
                );
                boom.getGames().add(game.getId());
                boom.setUpdated(Instant.now());
                return gameRepository.save(game)
                    .timeout(DB_TIMEOUT)
                    .flatMap(savedGame -> boomRepository.save(boom)
                        .timeout(DB_TIMEOUT)
                        .onErrorResume(err -> {
                            log.error("Failed to save boom {} after saving game {}; compensating by deleting game", boomId, savedGame.getId(), err);
                            return gameRepository.deleteById(savedGame.getId())
                                .timeout(DB_TIMEOUT)
                                .onErrorResume(delErr -> {
                                    log.warn("Compensation delete failed for orphaned game {}", savedGame.getId(), delErr);
                                    return Mono.empty();
                                })
                                .then(Mono.error(err));
                        })
                        .thenReturn(savedGame))
                    .map(GameDocumentMapper::toDto)
                    .map(dto -> GameVisibilitySanitizer.sanitize(dto, playerId));
            });
    }

    private Boom buildNewBoom(
        final String playerId,
        final CreateBoomRequest request,
        final GameVariant variant,
        final AiRisc aiRisc
    ) {
        final Boom boom = new Boom();
        boom.setId(ContractUtils.idGen(IdType.BOOM, 16));
        boom.setCreator(playerId);
        boom.setCreated(Instant.now());
        boom.setUpdated(Instant.now());
        boom.setDealer(RANDOM.nextInt(4));
        boom.setGameVariant(variant);
        boom.setAiRisc(aiRisc);
        boom.setPlayers(new ArrayList<>(request.players()));
        boom.setGames(new ArrayList<>());
        return boom;
    }
}
