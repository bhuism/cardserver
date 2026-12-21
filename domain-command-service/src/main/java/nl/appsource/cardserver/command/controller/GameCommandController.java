package nl.appsource.cardserver.command.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.command.api.GameCommandApi;
import nl.appsource.cardserver.command.service.GameCommandService;
import nl.appsource.cardserver.contracts.model.CreateGameRequest;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.security.PlayerIdResolver;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
public class GameCommandController implements GameCommandApi {

    private final GameCommandService gameCommandService;
    private final PlayerIdResolver playerIdResolver;

    public GameCommandController(
        final GameCommandService gameCommandService,
        final PlayerIdResolver playerIdResolver
    ) {
        this.gameCommandService = gameCommandService;
        this.playerIdResolver = playerIdResolver;
    }

    @Override
    public Mono<GameDto> createGame(final Mono<CreateGameRequest> request, final Jwt jwt) {
        log.info("Creating game");
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> request.flatMap(createGameRequest ->
                gameCommandService.createGame(playerId, createGameRequest)
            ));
    }

    @Override
    public Mono<Void> deleteGame(final String gameId, final Jwt jwt) {
        log.info("Deleting game {}", gameId);
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> gameCommandService.deleteGame(playerId, gameId));
    }

    @Override
    public Mono<Void> submitGameEvent(final String gameId, final Mono<GameEventCommand> command, final Jwt jwt) {
        log.info("Submitting game event for game {}", gameId);
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> command.flatMap(gameEventCommand ->
                gameCommandService.submitGameEvent(playerId, gameId, gameEventCommand)
            ));
    }
}
