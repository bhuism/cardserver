package nl.appsource.cardserver.query.api;

import nl.appsource.cardserver.contracts.model.ResyncSnapshotDto;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import reactor.core.publisher.Mono;

@RequestMapping("/api/v1/resync")
public interface ResyncApi {

    @GetMapping
    Mono<ResyncSnapshotDto> getResyncSnapshot(
        @AuthenticationPrincipal Jwt jwt,
        @RequestParam(name = "limit", defaultValue = "50") int limit
    );
}
