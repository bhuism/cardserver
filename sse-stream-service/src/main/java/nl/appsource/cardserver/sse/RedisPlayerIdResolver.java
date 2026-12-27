package nl.appsource.cardserver.sse;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import nl.appsource.cardserver.security.PlayerIdResolver;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Primary
@Component
@RegisterReflectionForBinding(RedisPlayerIdResolver.UserIdResponse.class)
public class RedisPlayerIdResolver implements PlayerIdResolver {

    private static final Duration QUERY_FALLBACK_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration CACHE_TTL = Duration.ofHours(24);
    private static final int CIRCUIT_FAILURE_THRESHOLD = 5;
    private static final long CIRCUIT_OPEN_DURATION_MS = 30_000L;

    private final ReactiveStringRedisTemplate redisTemplate;
    private final JwtClaimExtractor claimExtractor;
    private final WebClient queryWebClient;
    private final AtomicInteger consecutiveQueryFailures = new AtomicInteger(0);
    private final AtomicLong circuitOpenUntilMs = new AtomicLong(0L);

    public RedisPlayerIdResolver(
        final ReactiveStringRedisTemplate redisTemplate,
        final JwtClaimExtractor claimExtractor
    ) {
        this(redisTemplate, claimExtractor, new SseStreamProperties(), WebClient.builder());
    }

    @Autowired
    public RedisPlayerIdResolver(
        final ReactiveStringRedisTemplate redisTemplate,
        final JwtClaimExtractor claimExtractor,
        final SseStreamProperties properties,
        final ObjectProvider<WebClient.Builder> webClientBuilderProvider
    ) {
        this(redisTemplate, claimExtractor, properties, webClientBuilderProvider.getIfAvailable(WebClient::builder));
    }

    RedisPlayerIdResolver(
        final ReactiveStringRedisTemplate redisTemplate,
        final JwtClaimExtractor claimExtractor,
        final SseStreamProperties properties,
        final WebClient.Builder webClientBuilder
    ) {
        this.redisTemplate = redisTemplate;
        this.claimExtractor = claimExtractor;
        final String baseUrl = properties.getQueryServiceUrl();
        this.queryWebClient = (baseUrl != null && !baseUrl.isBlank())
            ? webClientBuilder.clone().baseUrl(baseUrl).build()
            : null;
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
            .timeout(QUERY_FALLBACK_TIMEOUT)
            .filter(id -> !id.isBlank())
            .onErrorResume(ex -> {
                log.warn("Failed to read user subject mapping from Redis for subject {}", subject, ex);
                return Mono.empty();
            })
            .switchIfEmpty(Mono.defer(() -> resolveFromQueryService(jwt, subject)))
            .switchIfEmpty(Mono.fromSupplier(() -> {
                log.debug("No Redis user subject mapping found for subject {}; falling back to {}", subject, fallbackId);
                return fallbackId;
            }));
    }

    private Mono<String> resolveFromQueryService(final Jwt jwt, final String subject) {
        if (queryWebClient == null || jwt.getTokenValue() == null || jwt.getTokenValue().isBlank()) {
            return Mono.empty();
        }
        final long now = System.currentTimeMillis();
        if (now < circuitOpenUntilMs.get()) {
            log.debug("Query service fallback circuit breaker open; skipping HTTP lookup for subject {}", subject);
            return Mono.empty();
        }
        return queryWebClient.get()
            .uri("/api/v1/users/me")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.getTokenValue())
            .retrieve()
            .bodyToMono(UserIdResponse.class)
            .timeout(QUERY_FALLBACK_TIMEOUT)
            .mapNotNull(UserIdResponse::id)
            .filter(id -> !id.isBlank())
            .doOnNext(id -> consecutiveQueryFailures.set(0))
            .flatMap(resolvedId -> cacheMapping(subject, resolvedId).thenReturn(resolvedId))
            .onErrorResume(ex -> {
                final int failures = consecutiveQueryFailures.incrementAndGet();
                if (failures >= CIRCUIT_FAILURE_THRESHOLD) {
                    circuitOpenUntilMs.set(System.currentTimeMillis() + CIRCUIT_OPEN_DURATION_MS);
                    log.warn(
                        "Query service fallback circuit breaker opened for {}ms after {} consecutive failures",
                        CIRCUIT_OPEN_DURATION_MS,
                        failures
                    );
                }
                log.warn("Failed to resolve Couchbase user ID from query service for subject {}", subject, ex);
                return Mono.empty();
            });
    }

    private Mono<Void> cacheMapping(final String subject, final String userId) {
        if (subject == null || subject.isBlank() || userId == null || userId.isBlank()) {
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
            .timeout(QUERY_FALLBACK_TIMEOUT)
            .onErrorResume(ex -> {
                log.warn("Failed to write back user subject mapping in Redis for subject {} -> {}", subject, userId, ex);
                return Mono.empty();
            })
            .then();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record UserIdResponse(String id) {
    }
}
