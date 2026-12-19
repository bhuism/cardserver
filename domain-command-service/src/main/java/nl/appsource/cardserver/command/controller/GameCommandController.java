package nl.appsource.cardserver.command.controller;

import nl.appsource.cardserver.command.api.GameCommandApi;
import nl.appsource.cardserver.command.service.GameCommandService;
import nl.appsource.cardserver.contracts.model.CreateGameRequest;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
public class GameCommandController implements GameCommandApi {

    private final GameCommandService gameCommandService;
    private final JwtClaimExtractor claimExtractor;

    public GameCommandController(
        final GameCommandService gameCommandService,
        final JwtClaimExtractor claimExtractor
    ) {
        this.gameCommandService = gameCommandService;
        this.claimExtractor = claimExtractor;
    }

    @Override
    public Mono<GameDto> createGame(final Jwt jwt, final CreateGameRequest request) {
        return gameCommandService.createGame(claimExtractor.extractPlayerId(jwt), request);
    }

    @Override
    public Mono<Void> deleteGame(final Jwt jwt, final String gameId) {
        return gameCommandService.deleteGame(claimExtractor.extractPlayerId(jwt), gameId);
    }

    @Override
    public Mono<Void> submitGameEvent(final Jwt jwt, final String gameId, final GameEventCommand command) {
        return gameCommandService.submitGameEvent(claimExtractor.extractPlayerId(jwt), gameId, command);
    }
}
