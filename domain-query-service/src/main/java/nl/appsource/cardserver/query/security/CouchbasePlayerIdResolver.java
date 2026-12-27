package nl.appsource.cardserver.query.security;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.repository.UserLookup;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import nl.appsource.cardserver.security.PlayerIdResolver;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;

@Slf4j
@Primary
@Component
public class CouchbasePlayerIdResolver implements PlayerIdResolver {

    private static final Duration LOOKUP_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration CACHE_TTL = Duration.ofHours(24);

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
            .timeout(LOOKUP_TIMEOUT)
            .filter(id -> !id.isBlank())
            .onErrorResume(ex -> {
                log.warn("Failed to read user subject mapping from Redis for subject {}", subject, ex);
                return Mono.empty();
            })
            .switchIfEmpty(Mono.defer(() -> resolveFromCouchbase(jwt, subject, fallbackId)));
    }

    private Mono<String> resolveFromCouchbase(final Jwt jwt, final String subject, final String fallbackId) {
        return UserLookup.findCanonicalUser(
            userRepository,
            subject,
            claimExtractor.extractEmail(jwt).orElse(null),
            fallbackId
        )
            .timeout(LOOKUP_TIMEOUT)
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
            .then(Mono.defer(() -> {
                final Mono<Boolean> expireMono = redisTemplate.expire(RedisStreams.USER_SUBJECT_TO_ID_KEY, CACHE_TTL);
                return expireMono == null ? Mono.empty() : expireMono;
            }))
            .timeout(LOOKUP_TIMEOUT)
            .onErrorResume(ex -> {
                log.warn("Failed to cache user subject mapping in Redis for subject {} -> {}", subject, userId, ex);
                return Mono.empty();
            })
            .then();
    }
}
