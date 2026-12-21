package nl.appsource.cardserver.query.security;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.repository.UserLookup;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import nl.appsource.cardserver.security.PlayerIdResolver;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Slf4j
@Primary
@Component
public class CouchbasePlayerIdResolver implements PlayerIdResolver {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final UserRepository userRepository;
    private final JwtClaimExtractor claimExtractor;

    public CouchbasePlayerIdResolver(
        final ReactiveStringRedisTemplate redisTemplate,
        final UserRepository userRepository,
        final JwtClaimExtractor claimExtractor
    ) {
        this.redisTemplate = redisTemplate;
        this.userRepository = userRepository;
        this.claimExtractor = claimExtractor;
    }

    @Override
    public Mono<String> resolvePlayerId(final Jwt jwt) {
        final String fallbackId = claimExtractor.extractPlayerId(jwt);
        final String subject = jwt.getSubject();
        if (subject == null || subject.isBlank()) {
            return Mono.just(fallbackId);
        }

        return redisTemplate.<String, String>opsForHash()
            .get(RedisStreams.USER_SUBJECT_TO_ID_KEY, subject)
            .filter(id -> !id.isBlank())
            .onErrorResume(ex -> {
                log.warn("Failed to read user subject mapping from Redis for subject {}", subject, ex);
                return Mono.empty();
            })
            .switchIfEmpty(Mono.defer(() -> resolveFromCouchbase(jwt, subject, fallbackId)));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        warmCache()
            .subscribe(
                count -> log.info("Warmed Redis user subject-to-id cache with {} entries", count),
                ex -> log.warn("Failed to warm Redis user subject-to-id cache on startup", ex)
            );
    }

    public Mono<Long> warmCache() {
        return userRepository.findAll()
            .filter(user -> user.getId() != null && !user.getId().isBlank()
                && user.getSubject() != null && !user.getSubject().isBlank())
            .collectList()
            .flatMapMany(users -> Flux.fromIterable(UserLookup.selectCanonicalUsersBySubject(users).entrySet()))
            .flatMap(entry -> cacheMapping(entry.getKey(), entry.getValue().getId()).thenReturn(entry.getValue().getId()))
            .count()
            .onErrorResume(ex -> {
                log.warn("Error while warming Redis user subject-to-id cache from Couchbase", ex);
                return Mono.just(0L);
            });
    }

    private Mono<String> resolveFromCouchbase(final Jwt jwt, final String subject, final String fallbackId) {
        return UserLookup.findCanonicalUser(
            userRepository,
            subject,
            claimExtractor.extractEmail(jwt).orElse(null),
            fallbackId
        )
            .map(User::getId)
            .flatMap(userId -> cacheMapping(subject, userId).thenReturn(userId))
            .defaultIfEmpty(fallbackId);
    }

    private Mono<Void> cacheMapping(final String subject, final String userId) {
        if (subject == null || subject.isBlank() || userId == null || userId.isBlank()) {
            return Mono.empty();
        }
        final Mono<Boolean> writeOp = subject.equals(userId)
            ? redisTemplate.<String, String>opsForHash().putIfAbsent(RedisStreams.USER_SUBJECT_TO_ID_KEY, subject, userId)
            : redisTemplate.<String, String>opsForHash().put(RedisStreams.USER_SUBJECT_TO_ID_KEY, subject, userId);
        return writeOp
            .onErrorResume(ex -> {
                log.warn("Failed to cache user subject mapping in Redis for subject {} -> {}", subject, userId, ex);
                return Mono.empty();
            })
            .then();
    }
}
