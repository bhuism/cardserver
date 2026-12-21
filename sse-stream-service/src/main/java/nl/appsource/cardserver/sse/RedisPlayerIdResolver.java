package nl.appsource.cardserver.sse;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import nl.appsource.cardserver.security.PlayerIdResolver;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Slf4j
@Primary
@Component
public class RedisPlayerIdResolver implements PlayerIdResolver {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final JwtClaimExtractor claimExtractor;

    public RedisPlayerIdResolver(
        final ReactiveStringRedisTemplate redisTemplate,
        final JwtClaimExtractor claimExtractor
    ) {
        this.redisTemplate = redisTemplate;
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
            .switchIfEmpty(Mono.fromSupplier(() -> {
                log.debug("No Redis user subject mapping found for subject {}; falling back to {}", subject, fallbackId);
                return fallbackId;
            }));
    }
}
