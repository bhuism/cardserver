package nl.appsource.cardserver.command.api;

import jakarta.validation.Valid;
import nl.appsource.cardserver.contracts.model.CreateGameRequest;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import reactor.core.publisher.Mono;

@RequestMapping("/api/v1/games")
public interface GameCommandApi {

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Mono<GameDto> createGame(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody CreateGameRequest request
    );

    @DeleteMapping("/{gameId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    Mono<Void> deleteGame(
        @AuthenticationPrincipal Jwt jwt,
        @PathVariable("gameId") String gameId
    );

    @PostMapping("/{gameId}/events")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Mono<Void> submitGameEvent(
        @AuthenticationPrincipal Jwt jwt,
        @PathVariable("gameId") String gameId,
        @Valid @RequestBody GameEventCommand command
    );
}
