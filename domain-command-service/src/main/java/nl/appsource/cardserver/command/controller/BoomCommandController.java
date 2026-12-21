package nl.appsource.cardserver.command.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.command.api.BoomCommandApi;
import nl.appsource.cardserver.command.service.BoomCommandService;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.CreateBoomRequest;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.security.PlayerIdResolver;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
public class BoomCommandController implements BoomCommandApi {

    private final BoomCommandService boomCommandService;
    private final PlayerIdResolver playerIdResolver;

    public BoomCommandController(
        final BoomCommandService boomCommandService,
        final PlayerIdResolver playerIdResolver
    ) {
        this.boomCommandService = boomCommandService;
        this.playerIdResolver = playerIdResolver;
    }

    @Override
    public Mono<BoomDto> createBoom(final Mono<CreateBoomRequest> request, final Jwt jwt) {
        log.info("Creating boom");
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> request.flatMap(createBoomRequest ->
                boomCommandService.createBoom(playerId, createBoomRequest)
            ));
    }

    @Override
    public Mono<GameDto> playBoom(final String boomId, final Jwt jwt) {
        log.info("Playing boom {}", boomId);
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> boomCommandService.playBoom(playerId, boomId));
    }
}
