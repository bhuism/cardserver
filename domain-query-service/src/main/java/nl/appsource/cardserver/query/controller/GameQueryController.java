package nl.appsource.cardserver.query.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.util.GameVisibilitySanitizer;
import nl.appsource.cardserver.documents.mapper.GameDocumentMapper;
import nl.appsource.cardserver.documents.repository.GameRepository;
import nl.appsource.cardserver.query.api.GameQueryApi;
import nl.appsource.cardserver.security.AuthorizationPredicates;
import nl.appsource.cardserver.security.PlayerIdResolver;
import nl.appsource.cardserver.webflux.ForbiddenException;
import nl.appsource.cardserver.webflux.NotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
public class GameQueryController implements GameQueryApi {

    private final GameRepository gameRepository;
    private final PlayerIdResolver playerIdResolver;

    public GameQueryController(
        final GameRepository gameRepository,
        final PlayerIdResolver playerIdResolver
    ) {
        this.gameRepository = gameRepository;
        this.playerIdResolver = playerIdResolver;
    }

    @Override
    public Flux<GameDto> getGames(final Integer limit, final Jwt jwt) {
        log.info("Getting games with limit {}", limit);
        final int safeLimit = Math.max(1, Math.min(limit == null ? 50 : limit, 200));
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .doOnNext(playerId -> log.info("Player id: {}", playerId))
            .flatMapMany(playerId -> gameRepository.findGamesByUserId(playerId, safeLimit)
                .map(GameDocumentMapper::toDto)
                .map(dto -> GameVisibilitySanitizer.sanitize(dto, playerId)));
    }

    @Override
    public Mono<GameDto> getGame(final String gameId, final Jwt jwt) {
        log.info("Getting game {}", gameId);
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> gameRepository.findById(gameId)
                .switchIfEmpty(Mono.error(new NotFoundException("Game not found: " + gameId)))
                .flatMap(game -> {
                    if (!AuthorizationPredicates.isPlayerInGame(playerId, game.getPlayers(), game.getCreator())) {
                        return Mono.error(new ForbiddenException("Player is not part of game: " + gameId));
                    }
                    return Mono.just(GameVisibilitySanitizer.sanitize(GameDocumentMapper.toDto(game), playerId));
                }));
    }
}
