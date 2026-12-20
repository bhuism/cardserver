package nl.appsource.cardserver.query.api;

import nl.appsource.cardserver.contracts.model.GameDto;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RequestMapping("/api/v1/games")
public interface GameQueryApi {

    @GetMapping
    Flux<GameDto> getGames(
        @AuthenticationPrincipal Jwt jwt,
        @RequestParam(name = "limit", defaultValue = "50") int limit
    );

    @GetMapping("/{gameId}")
    Mono<GameDto> getGame(
        @AuthenticationPrincipal Jwt jwt,
        @PathVariable("gameId") String gameId
    );
}
