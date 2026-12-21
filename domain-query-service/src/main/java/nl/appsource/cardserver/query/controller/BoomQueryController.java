package nl.appsource.cardserver.query.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.documents.mapper.BoomDocumentMapper;
import nl.appsource.cardserver.documents.repository.BoomRepository;
import nl.appsource.cardserver.query.api.BoomQueryApi;
import nl.appsource.cardserver.security.AuthorizationPredicates;
import nl.appsource.cardserver.security.PlayerIdResolver;
import nl.appsource.cardserver.webflux.ForbiddenException;
import nl.appsource.cardserver.webflux.NotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
public class BoomQueryController implements BoomQueryApi {

    private final BoomRepository boomRepository;
    private final PlayerIdResolver playerIdResolver;

    public BoomQueryController(
        final BoomRepository boomRepository,
        final PlayerIdResolver playerIdResolver
    ) {
        this.boomRepository = boomRepository;
        this.playerIdResolver = playerIdResolver;
    }

    @Override
    public Flux<BoomDto> getBooms(final Integer limit, final Jwt jwt) {
        log.info("Getting booms with limit {}", limit);
        final int safeLimit = Math.max(1, Math.min(limit == null ? 50 : limit, 200));
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMapMany(playerId -> boomRepository.findBoomsByUserId(playerId, safeLimit)
                .map(BoomDocumentMapper::toDto));
    }

    @Override
    public Mono<BoomDto> getBoom(final String boomId, final Jwt jwt) {
        log.info("Getting boom {}", boomId);
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> boomRepository.findById(boomId)
                .switchIfEmpty(Mono.error(new NotFoundException("Boom not found: " + boomId)))
                .flatMap(boom -> {
                    if (!AuthorizationPredicates.isPlayerInGame(playerId, boom.getPlayers(), boom.getCreator())) {
                        return Mono.error(new ForbiddenException("Player is not part of boom: " + boomId));
                    }
                    return Mono.just(BoomDocumentMapper.toDto(boom));
                }));
    }
}
