package nl.appsource.cardserver.sse;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
public class RedisSseSessionStore implements SseSessionStore {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final JsonMapper jsonMapper;
    private final SseStreamProperties properties;
    private final Clock clock;
    private final String nodeId;

    @Autowired
    public RedisSseSessionStore(
        final ReactiveStringRedisTemplate redisTemplate,
        final JsonMapper jsonMapper,
        final SseStreamProperties properties,
        final Clock clock
    ) {
        this(redisTemplate, jsonMapper, properties, clock, resolveNodeId());
    }

    RedisSseSessionStore(
        final ReactiveStringRedisTemplate redisTemplate,
        final JsonMapper jsonMapper,
        final SseStreamProperties properties,
        final Clock clock,
        final String nodeId
    ) {
        this.redisTemplate = redisTemplate;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
        this.clock = clock;
        this.nodeId = nodeId;
    }

    @Override
    public Mono<SseSession> openOrResume(
        final String requestedSessionId,
        final String playerId,
        final String subject,
        final String requestedLastEventId,
        final Instant expiresAt
    ) {
        final Instant now = clock.instant();
        final String normalizedRequestedLastEventId = normalizeBlank(requestedLastEventId);
        final String normalizedRequestedSessionId = normalizeBlank(requestedSessionId);

        final Mono<SseSession> sessionMono = normalizedRequestedSessionId == null
            ? Mono.fromSupplier(() -> newSession(playerId, subject, normalizedRequestedLastEventId, now, expiresAt))
            : findById(normalizedRequestedSessionId)
                .filter(existing -> playerId.equals(existing.playerId()))
                .map(existing -> {
                    final String effectiveLastEventId = normalizedRequestedLastEventId != null
                        ? normalizedRequestedLastEventId
                        : normalizeBlank(existing.lastEventId());
                    return existing.withResumed(nodeId, effectiveLastEventId, now, expiresAt);
                })
                .switchIfEmpty(Mono.fromSupplier(() -> newSession(playerId, subject, normalizedRequestedLastEventId, now, expiresAt)));

        return sessionMono.flatMap(this::persistActiveSession);
    }

    @Override
    public Mono<SseSession> findById(final String sessionId) {
        final String normalizedId = normalizeBlank(sessionId);
        if (normalizedId == null) {
            return Mono.empty();
        }
        return redisTemplate.opsForValue()
            .get(sessionKey(normalizedId))
            .flatMap(this::deserialize)
            .flatMap(this::overlayLastEventId)
            .onErrorResume(ex -> {
                log.warn("Failed to load SSE session {} from Redis", normalizedId, ex);
                return Mono.empty();
            });
    }

    @Override
    public Flux<SseSession> findAll() {
        final ScanOptions scanOptions = ScanOptions.scanOptions()
            .match(properties.getSessionKeyPrefix() + "*")
            .build();
        return redisTemplate.scan(scanOptions)
            .flatMap(key -> redisTemplate.opsForValue()
                .get(key)
                .flatMap(this::deserialize)
                .onErrorResume(ex -> {
                    log.warn("Failed to load SSE session at key {} from Redis", key, ex);
                    return Mono.empty();
                }))
            .onErrorResume(ex -> {
                log.warn("Failed to scan SSE sessions from Redis", ex);
                return Flux.empty();
            });
    }

    @Override
    public Flux<SseSession> findActiveByPlayerId(final String playerId) {
        final String normalizedPlayerId = normalizeBlank(playerId);
        if (normalizedPlayerId == null) {
            return Flux.empty();
        }
        final String indexKey = playerSessionsKey(normalizedPlayerId);
        return redisTemplate.opsForSet()
            .members(indexKey)
            .flatMap(sessionId -> findById(sessionId)
                .filter(session -> session.status() == SseSessionStatus.ACTIVE && normalizedPlayerId.equals(session.playerId()))
                .switchIfEmpty(Mono.defer(() -> redisTemplate.opsForSet()
                    .remove(indexKey, sessionId)
                    .onErrorResume(ex -> {
                        log.debug("Failed to prune stale SSE session {} for player {}", sessionId, normalizedPlayerId, ex);
                        return Mono.empty();
                    })
                    .then(Mono.empty()))))
            .onErrorResume(ex -> {
                log.warn("Failed to list active SSE sessions for player {}", normalizedPlayerId, ex);
                return Flux.empty();
            });
    }

    @Override
    public Flux<String> findOnlinePlayerIds() {
        final double nowMillis = clock.instant().toEpochMilli();
        final String onlineKey = properties.getOnlinePlayersKey();
        final Mono<Long> pruneExpired = redisTemplate.opsForZSet()
            .removeRangeByScore(onlineKey, Range.closed(Double.NEGATIVE_INFINITY, nowMillis))
            .onErrorResume(ex -> {
                log.debug("Failed to prune expired online players from Redis sorted set {}", onlineKey, ex);
                return Mono.just(0L);
            });
        return pruneExpired
            .thenMany(redisTemplate.opsForZSet()
                .rangeByScore(onlineKey, Range.rightUnbounded(Range.Bound.exclusive(nowMillis))))
            .filter(playerId -> playerId != null && !playerId.isBlank())
            .onErrorResume(ex -> {
                log.warn("Failed to query online players from Redis sorted set {}", onlineKey, ex);
                return Flux.empty();
            });
    }

    @Override
    public Mono<Void> recordEvent(final String sessionId, final String eventId) {
        final String normalizedSessionId = normalizeBlank(sessionId);
        final String normalizedEventId = normalizeBlank(eventId);
        if (normalizedSessionId == null || normalizedEventId == null) {
            return Mono.empty();
        }
        return redisTemplate.opsForValue()
            .set(lastEventKey(normalizedSessionId), normalizedEventId, properties.getSessionTtl())
            .then()
            .onErrorResume(ex -> {
                log.warn("Failed to record lastEventId {} for SSE session {}", normalizedEventId, normalizedSessionId, ex);
                return Mono.empty();
            });
    }

    @Override
    public Mono<Void> touch(final String sessionId) {
        final String normalizedSessionId = normalizeBlank(sessionId);
        if (normalizedSessionId == null) {
            return Mono.empty();
        }
        return findById(normalizedSessionId)
            .map(session -> session.withHeartbeat(clock.instant()))
            .flatMap(this::persistActiveSession)
            .then()
            .onErrorResume(ex -> {
                log.warn("Failed to refresh heartbeat for SSE session {}", normalizedSessionId, ex);
                return Mono.empty();
            });
    }

    @Override
    public Mono<Void> disconnect(final String sessionId, final String playerId) {
        final String normalizedSessionId = normalizeBlank(sessionId);
        if (normalizedSessionId == null) {
            return Mono.empty();
        }
        final String normalizedPlayerId = normalizeBlank(playerId);
        final Mono<Void> removeFromIndex = normalizedPlayerId == null
            ? Mono.empty()
            : redisTemplate.opsForSet()
                .remove(playerSessionsKey(normalizedPlayerId), normalizedSessionId)
                .then(Mono.defer(() -> {
                    final Mono<Long> sizeMono = redisTemplate.opsForSet().size(playerSessionsKey(normalizedPlayerId));
                    return sizeMono == null ? Mono.just(0L) : sizeMono;
                }))
                .flatMap(remaining -> remaining != null && remaining > 0L
                    ? Mono.empty()
                    : redisTemplate.opsForZSet().remove(properties.getOnlinePlayersKey(), normalizedPlayerId).then())
                .onErrorResume(ex -> {
                    log.warn("Failed to remove SSE session {} from player {} index", normalizedSessionId, normalizedPlayerId, ex);
                    return Mono.empty();
                });

        final Duration disconnectTtl = properties.getSessionDisconnectTtl();
        final Mono<Void> updateSession = (disconnectTtl == null || disconnectTtl.isZero() || disconnectTtl.isNegative())
            ? Mono.whenDelayError(
                redisTemplate.delete(sessionKey(normalizedSessionId)),
                redisTemplate.delete(lastEventKey(normalizedSessionId))
            )
            : findById(normalizedSessionId)
                .map(session -> session.withDisconnected(clock.instant()))
                .flatMap(disconnected -> writeSession(disconnected, disconnectTtl))
                .then(Mono.defer(() -> redisTemplate.delete(lastEventKey(normalizedSessionId))))
                .then();

        return Mono.whenDelayError(
            removeFromIndex,
            updateSession.onErrorResume(ex -> {
                log.warn("Failed to mark SSE session {} disconnected in Redis", normalizedSessionId, ex);
                return Mono.empty();
            })
        ).onErrorResume(ex -> {
            log.warn("Failed to finalize disconnect for SSE session {}", normalizedSessionId, ex);
            return Mono.empty();
        });
    }

    private SseSession newSession(
        final String playerId,
        final String subject,
        final String lastEventId,
        final Instant now,
        final Instant expiresAt
    ) {
        return new SseSession(
            UUID.randomUUID().toString(),
            playerId,
            subject,
            nodeId,
            lastEventId,
            now,
            now,
            expiresAt,
            SseSessionStatus.ACTIVE
        );
    }

    private Mono<SseSession> persistActiveSession(final SseSession session) {
        final Duration ttl = properties.getSessionTtl();
        final String indexKey = playerSessionsKey(session.playerId());
        final double expiresAtMillis = clock.instant().plus(ttl).toEpochMilli();
        final Mono<Void> clearStaleCursor = session.lastEventId() == null
            ? Mono.empty()
            : redisTemplate.opsForValue().set(lastEventKey(session.sessionId()), session.lastEventId(), ttl).then();
        return writeSession(session, ttl)
            .then(clearStaleCursor)
            .then(redisTemplate.opsForSet().add(indexKey, session.sessionId()))
            .then(redisTemplate.expire(indexKey, ttl))
            .then(redisTemplate.opsForZSet().add(properties.getOnlinePlayersKey(), session.playerId(), expiresAtMillis))
            .thenReturn(session);
    }

    private Mono<SseSession> overlayLastEventId(final SseSession session) {
        final Mono<String> cursorMono = redisTemplate.opsForValue().get(lastEventKey(session.sessionId()));
        if (cursorMono == null) {
            return Mono.just(session);
        }
        return cursorMono
            .filter(id -> !id.isBlank() && !id.equals(session.lastEventId()))
            .map(id -> session.withLastEventId(id, session.lastActivityAt()))
            .defaultIfEmpty(session)
            .onErrorReturn(session);
    }

    private Mono<Boolean> writeSession(final SseSession session, final Duration ttl) {
        return Mono.fromCallable(() -> jsonMapper.writeValueAsString(session))
            .flatMap(json -> redisTemplate.opsForValue().set(sessionKey(session.sessionId()), json, ttl));
    }

    private Mono<SseSession> deserialize(final String json) {
        return Mono.fromCallable(() -> jsonMapper.readValue(json, SseSession.class))
            .onErrorResume(ex -> {
                log.warn("Failed to deserialize SSE session JSON from Redis", ex);
                return Mono.empty();
            });
    }

    String sessionKey(final String sessionId) {
        return properties.getSessionKeyPrefix() + sessionId;
    }

    String playerSessionsKey(final String playerId) {
        return properties.getPlayerSessionsKeyPrefix() + playerId;
    }

    String lastEventKey(final String sessionId) {
        return properties.getSessionLastEventKeyPrefix() + sessionId;
    }

    private static String normalizeBlank(final String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    private static String resolveNodeId() {
        final String hostname = System.getenv("HOSTNAME");
        if (hostname != null && !hostname.isBlank()) {
            return hostname;
        }
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (final UnknownHostException ex) {
            return "unknown";
        }
    }
}
