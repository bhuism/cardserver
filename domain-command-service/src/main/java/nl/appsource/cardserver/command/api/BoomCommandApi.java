package nl.appsource.cardserver.command.api;

import jakarta.validation.Valid;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.CreateBoomRequest;
import nl.appsource.cardserver.contracts.model.GameDto;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import reactor.core.publisher.Mono;

@RequestMapping("/api/v1/booms")
public interface BoomCommandApi {

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Mono<BoomDto> createBoom(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody CreateBoomRequest request
    );

    @PostMapping("/{boomId}/play")
    Mono<GameDto> playBoom(
        @AuthenticationPrincipal Jwt jwt,
        @PathVariable("boomId") String boomId
    );
}
