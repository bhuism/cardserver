package nl.appsource.cardserver.cdc;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
public class RedisLeaderElector {

    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(5);

    private static final RedisScript<Long> RENEW_SCRIPT = new DefaultRedisScript<>(
        "if redis.call('GET', KEYS[1]) == ARGV[1] then "
            + "return redis.call('PEXPIRE', KEYS[1], ARGV[2]) "
            + "else return 0 end",
        Long.class
    );

    private static final RedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
        "if redis.call('GET', KEYS[1]) == ARGV[1] then "
            + "return redis.call('DEL', KEYS[1]) "
            + "else return 0 end",
        Long.class
    );

    private final ReactiveStringRedisTemplate redisTemplate;
    private final CdcProperties properties;
    private final String instanceId;

    @Autowired
    public RedisLeaderElector(
        final ReactiveStringRedisTemplate redisTemplate,
        final CdcProperties properties
    ) {
        this(redisTemplate, properties, resolveInstanceId());
    }

    RedisLeaderElector(
        final ReactiveStringRedisTemplate redisTemplate,
        final CdcProperties properties,
        final String instanceId
    ) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
        this.instanceId = instanceId;
    }

    public String getInstanceId() {
        return instanceId;
    }

    public Mono<Boolean> tryAcquire() {
        return redisTemplate.opsForValue()
            .setIfAbsent(properties.getLeaderLockKey(), instanceId, properties.getLeaderLeaseTtl())
            .timeout(REDIS_TIMEOUT)
            .defaultIfEmpty(false)
            .onErrorResume(ex -> {
                log.warn("Failed to acquire Redis leader lease '{}' for instance {}", properties.getLeaderLockKey(), instanceId, ex);
                return Mono.just(false);
            });
    }

    public Mono<Boolean> renew() {
        final String ttlMillis = String.valueOf(properties.getLeaderLeaseTtl().toMillis());
        return redisTemplate.execute(RENEW_SCRIPT, List.of(properties.getLeaderLockKey()), List.of(instanceId, ttlMillis))
            .next()
            .timeout(REDIS_TIMEOUT)
            .map(result -> Long.valueOf(1L).equals(result))
            .defaultIfEmpty(false)
            .onErrorResume(ex -> {
                log.warn("Failed to renew Redis leader lease '{}' for instance {}", properties.getLeaderLockKey(), instanceId, ex);
                return Mono.just(false);
            });
    }

    public Mono<Boolean> release() {
        return redisTemplate.execute(RELEASE_SCRIPT, List.of(properties.getLeaderLockKey()), List.of(instanceId))
            .next()
            .timeout(REDIS_TIMEOUT)
            .map(result -> Long.valueOf(1L).equals(result))
            .defaultIfEmpty(false)
            .onErrorResume(ex -> {
                log.warn("Failed to release Redis leader lease '{}' for instance {}", properties.getLeaderLockKey(), instanceId, ex);
                return Mono.just(false);
            });
    }

    private static String resolveInstanceId() {
        final String hostname = System.getenv("HOSTNAME");
        final String base;
        if (hostname != null && !hostname.isBlank()) {
            base = hostname;
        } else {
            String host = "cdc";
            try {
                host = InetAddress.getLocalHost().getHostName();
            } catch (final UnknownHostException ignored) {
                // fall back to default prefix
            }
            base = host;
        }
        return base + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
