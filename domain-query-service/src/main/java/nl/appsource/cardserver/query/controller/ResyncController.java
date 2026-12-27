package nl.appsource.cardserver.query.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.InvitesDto;
import nl.appsource.cardserver.contracts.model.PublicUserDto;
import nl.appsource.cardserver.contracts.model.ResyncSnapshotDto;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.documents.mapper.BoomDocumentMapper;
import nl.appsource.cardserver.documents.mapper.GameDocumentMapper;
import nl.appsource.cardserver.documents.repository.BoomRepository;
import nl.appsource.cardserver.documents.repository.GameRepository;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.query.api.ResyncApi;
import nl.appsource.cardserver.query.sanitizer.GameVisibilitySanitizer;
import nl.appsource.cardserver.query.sanitizer.UserVisibilitySanitizer;
import nl.appsource.cardserver.security.PlayerIdResolver;
import nl.appsource.cardserver.webflux.NotFoundException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.Limit;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

@Slf4j
@RestController
public class ResyncController implements ResyncApi {

    private static final Duration RESYNC_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(3);

    private final UserRepository userRepository;
    private final GameRepository gameRepository;
    private final BoomRepository boomRepository;
    private final GameVisibilitySanitizer gameSanitizer;
    private final UserVisibilitySanitizer userSanitizer;
    private final UserQueryController userQueryController;
    private final PlayerIdResolver playerIdResolver;
    private final ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider;

    public ResyncController(
        final UserRepository userRepository,
        final GameRepository gameRepository,
        final BoomRepository boomRepository,
        final GameVisibilitySanitizer gameSanitizer,
        final UserVisibilitySanitizer userSanitizer,
        final UserQueryController userQueryController,
        final PlayerIdResolver playerIdResolver,
        final ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider
    ) {
        this.userRepository = userRepository;
        this.gameRepository = gameRepository;
        this.boomRepository = boomRepository;
        this.gameSanitizer = gameSanitizer;
        this.userSanitizer = userSanitizer;
        this.userQueryController = userQueryController;
        this.playerIdResolver = playerIdResolver;
        this.redisTemplateProvider = redisTemplateProvider;
    }

    @Override
    public Mono<ResyncSnapshotDto> getResyncSnapshot(final Integer limit, final Jwt jwt) {
        log.info("Getting resync snapshot with limit {}", limit);
        final int safeLimit = Math.max(1, Math.min(limit == null ? 50 : limit, 200));

        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> resolveLatestEventId().flatMap(latestEventId -> {
                final Mono<UserDto> selfMono = userRepository.findById(playerId)
                    .switchIfEmpty(Mono.error(new NotFoundException("User not found: " + playerId)))
                    .map(userSanitizer::toSelf);

                final Mono<List<PublicUserDto>> friendsMono = userRepository.getFriends(playerId)
                    .map(userSanitizer::toPublic)
                    .collectList();

                final Mono<List<GameDto>> gamesMono = gameRepository.findGamesByUserId(playerId, safeLimit)
                    .map(GameDocumentMapper::toDto)
                    .map(dto -> gameSanitizer.sanitizeForPlayer(dto, playerId))
                    .collectList();

                final Mono<List<BoomDto>> boomsMono = boomRepository.findBoomsByUserId(playerId, safeLimit)
                    .map(BoomDocumentMapper::toDto)
                    .collectList();

                final Mono<InvitesDto> invitesMono = userQueryController.computeInvites(playerId);

                return Mono.zip(selfMono, friendsMono, gamesMono, boomsMono, invitesMono)
                    .timeout(RESYNC_TIMEOUT)
                    .map(tuple -> new ResyncSnapshotDto(
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3(),
                        tuple.getT4(),
                        tuple.getT5(),
                        latestEventId.orElse(null)
                    ));
            }));
    }

    private Mono<Optional<String>> resolveLatestEventId() {
        final ReactiveStringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            return Mono.just(Optional.empty());
        }
        return redisTemplate.opsForStream()
            .reverseRange(RedisStreams.DOMAIN_EVENTS, Range.unbounded(), Limit.limit().count(1))
            .next()
            .timeout(REDIS_TIMEOUT)
            .map(record -> Optional.of(record.getId().getValue()))
            .defaultIfEmpty(Optional.empty())
            .onErrorResume(ex -> {
                log.warn("Failed to resolve latest event ID from Redis stream {}", RedisStreams.DOMAIN_EVENTS, ex);
                return Mono.just(Optional.empty());
            });
    }
}
