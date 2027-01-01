package nl.appsource.cardserver.security;

import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.repository.UserLookup;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.events.RedisUserSubjectCache;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Optional;

@Primary
@Component
@ConditionalOnBean({ReactiveStringRedisTemplate.class, UserRepository.class})
public class CouchbasePlayerIdResolver implements PlayerIdResolver {

    private static final Duration LOOKUP_TIMEOUT = Duration.ofSeconds(3);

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
        final Optional<String> canonicalClaim = claimExtractor.extractCanonicalPlayerId(jwt);
        if (canonicalClaim.isPresent()) {
            return Mono.just(canonicalClaim.get());
        }
        final String fallbackId = claimExtractor.extractPlayerId(jwt);
        final String subject = jwt.getSubject();
        if (subject == null || subject.isBlank()) {
            return Mono.just(fallbackId);
        }

        return RedisUserSubjectCache.findUserId(redisTemplate, subject, LOOKUP_TIMEOUT)
            .switchIfEmpty(Mono.defer(() -> resolveFromCouchbase(jwt, subject, fallbackId)));
    }

    public Mono<Void> cacheMapping(final String subject, final String userId) {
        return RedisUserSubjectCache.cacheMapping(redisTemplate, subject, userId, LOOKUP_TIMEOUT);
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
}
