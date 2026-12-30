package nl.appsource.cardserver.cdc;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Slf4j
@Component
public class RedisDcpCheckpointStore {

    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(5);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final CdcProperties properties;

    public RedisDcpCheckpointStore(
        final ReactiveStringRedisTemplate redisTemplate,
        final CdcProperties properties
    ) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    public Mono<byte[]> loadCheckpoint() {
        if (!properties.isCheckpointEnabled()) {
            return Mono.empty();
        }
        return redisTemplate.opsForValue()
            .get(properties.getCheckpointKey())
            .timeout(REDIS_TIMEOUT)
            .filter(value -> !value.isBlank())
            .map(value -> value.getBytes(StandardCharsets.UTF_8))
            .onErrorResume(ex -> {
                log.warn("Failed to load DCP checkpoint from Redis key '{}'", properties.getCheckpointKey(), ex);
                return Mono.empty();
            });
    }

    public Mono<Boolean> saveCheckpoint(final byte[] sessionStateJson) {
        if (!properties.isCheckpointEnabled() || sessionStateJson == null || sessionStateJson.length == 0) {
            return Mono.just(false);
        }
        final String payload = new String(sessionStateJson, StandardCharsets.UTF_8);
        return redisTemplate.opsForValue()
            .set(properties.getCheckpointKey(), payload, properties.getCheckpointTtl())
            .timeout(REDIS_TIMEOUT)
            .defaultIfEmpty(false)
            .onErrorResume(ex -> {
                log.warn("Failed to save DCP checkpoint to Redis key '{}'", properties.getCheckpointKey(), ex);
                return Mono.just(false);
            });
    }
}
