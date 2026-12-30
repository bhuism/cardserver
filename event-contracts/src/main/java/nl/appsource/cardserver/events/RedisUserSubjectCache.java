package nl.appsource.cardserver.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Mono;

import java.time.Duration;

public final class RedisUserSubjectCache {

    private static final Logger LOG = LoggerFactory.getLogger(RedisUserSubjectCache.class);
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration CACHE_TTL = Duration.ofHours(24);

    private RedisUserSubjectCache() {
    }

    public static Mono<String> findUserId(final ReactiveStringRedisTemplate redisTemplate, final String subject) {
        return findUserId(redisTemplate, subject, DEFAULT_TIMEOUT);
    }

    public static Mono<String> findUserId(
        final ReactiveStringRedisTemplate redisTemplate,
        final String subject,
        final Duration timeout
    ) {
        if (redisTemplate == null || subject == null || subject.isBlank()) {
            return Mono.empty();
        }
        return redisTemplate.<String, String>opsForHash()
            .get(RedisStreams.USER_SUBJECT_TO_ID_KEY, subject)
            .timeout(timeout)
            .filter(id -> !id.isBlank())
            .onErrorResume(ex -> {
                LOG.warn("Failed to read user subject mapping from Redis for subject {}", subject, ex);
                return Mono.empty();
            });
    }

    public static Mono<Void> cacheMapping(
        final ReactiveStringRedisTemplate redisTemplate,
        final String subject,
        final String userId
    ) {
        return cacheMapping(redisTemplate, subject, userId, DEFAULT_TIMEOUT);
    }

    public static Mono<Void> cacheMapping(
        final ReactiveStringRedisTemplate redisTemplate,
        final String subject,
        final String userId,
        final Duration timeout
    ) {
        if (redisTemplate == null || subject == null || subject.isBlank() || userId == null || userId.isBlank()) {
            return Mono.empty();
        }
        final Mono<Boolean> writeOp = subject.equals(userId)
            ? redisTemplate.<String, String>opsForHash().putIfAbsent(RedisStreams.USER_SUBJECT_TO_ID_KEY, subject, userId)
            : redisTemplate.<String, String>opsForHash().put(RedisStreams.USER_SUBJECT_TO_ID_KEY, subject, userId);
        if (writeOp == null) {
            return Mono.empty();
        }
        return writeOp
            .then(Mono.defer(() -> {
                final Mono<Boolean> expireMono = redisTemplate.expire(RedisStreams.USER_SUBJECT_TO_ID_KEY, CACHE_TTL);
                return expireMono == null ? Mono.empty() : expireMono;
            }))
            .timeout(timeout)
            .onErrorResume(ex -> {
                LOG.warn("Failed to cache user subject mapping in Redis for subject {} -> {}", subject, userId, ex);
                return Mono.empty();
            })
            .then();
    }
}
