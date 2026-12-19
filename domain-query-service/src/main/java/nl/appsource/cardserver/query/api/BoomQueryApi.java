package nl.appsource.cardserver.query.api;

import nl.appsource.cardserver.contracts.model.BoomDto;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RequestMapping("/api/v1/booms")
public interface BoomQueryApi {

    @GetMapping
    Flux<BoomDto> getBooms(
        @AuthenticationPrincipal Jwt jwt,
        @RequestParam(name = "limit", defaultValue = "50") int limit
    );

    @GetMapping("/{boomId}")
    Mono<BoomDto> getBoom(
        @AuthenticationPrincipal Jwt jwt,
        @PathVariable("boomId") String boomId
    );
}
