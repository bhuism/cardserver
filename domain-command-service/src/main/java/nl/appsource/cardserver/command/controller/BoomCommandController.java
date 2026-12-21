package nl.appsource.cardserver.command.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.command.api.BoomCommandApi;
import nl.appsource.cardserver.command.service.BoomCommandService;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.CreateBoomRequest;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
public class BoomCommandController implements BoomCommandApi {

    private final BoomCommandService boomCommandService;
    private final JwtClaimExtractor claimExtractor;

    public BoomCommandController(
        final BoomCommandService boomCommandService,
        final JwtClaimExtractor claimExtractor
    ) {
        this.boomCommandService = boomCommandService;
        this.claimExtractor = claimExtractor;
    }

    @Override
    public Mono<BoomDto> createBoom(final Mono<CreateBoomRequest> request, final Jwt jwt) {
        log.debug("Creating boom");
        return request.flatMap(createBoomRequest ->
            boomCommandService.createBoom(claimExtractor.extractPlayerId(jwt), createBoomRequest)
        );
    }

    @Override
    public Mono<GameDto> playBoom(final String boomId, final Jwt jwt) {
        log.debug("Playing boom {}", boomId);
        return boomCommandService.playBoom(claimExtractor.extractPlayerId(jwt), boomId);
    }
}
