package nl.appsource.cardserver.command.controller;

import nl.appsource.cardserver.command.api.BoomCommandApi;
import nl.appsource.cardserver.command.service.BoomCommandService;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.CreateBoomRequest;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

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
        return request.flatMap(createBoomRequest ->
            boomCommandService.createBoom(claimExtractor.extractPlayerId(jwt), createBoomRequest)
        );
    }

    @Override
    public Mono<GameDto> playBoom(final String boomId, final Jwt jwt) {
        return boomCommandService.playBoom(claimExtractor.extractPlayerId(jwt), boomId);
    }
}
