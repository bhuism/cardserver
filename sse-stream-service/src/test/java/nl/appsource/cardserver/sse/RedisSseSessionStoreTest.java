package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.events.RedisStreams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.core.ReactiveSetOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.data.redis.core.ReactiveZSetOperations;
import org.springframework.data.redis.core.ScanOptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisSseSessionStoreTest {

    private final Map<String, String> values = new ConcurrentHashMap<>();
    private final Map<String, Duration> ttls = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> sets = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Double>> zsets = new ConcurrentHashMap<>();

    private ReactiveStringRedisTemplate redisTemplate;
    private ReactiveValueOperations<String, String> valueOps;
    private ReactiveSetOperations<String, String> setOps;
    private ReactiveZSetOperations<String, String> zSetOps;
    private SseStreamProperties properties;
    private AtomicReference<Instant> currentTime;
    private RedisSseSessionStore store;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        values.clear();
        ttls.clear();
        sets.clear();
        zsets.clear();

        redisTemplate = mock(ReactiveStringRedisTemplate.class);
        valueOps = mock(ReactiveValueOperations.class);
        setOps = mock(ReactiveSetOperations.class);
        zSetOps = mock(ReactiveZSetOperations.class);

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(redisTemplate.opsForSet()).thenReturn(setOps);
        when(redisTemplate.opsForZSet()).thenReturn(zSetOps);

        when(valueOps.set(anyString(), anyString(), any(Duration.class))).thenAnswer(inv -> {
            final String key = inv.getArgument(0);
            final String val = inv.getArgument(1);
            final Duration ttl = inv.getArgument(2);
            values.put(key, val);
            ttls.put(key, ttl);
            return Mono.just(true);
        });
        when(valueOps.get(anyString())).thenAnswer(inv -> {
            final String val = values.get(inv.getArgument(0));
            return val == null ? Mono.empty() : Mono.just(val);
        });
        when(redisTemplate.delete(anyString())).thenAnswer(inv -> {
            final String key = inv.getArgument(0);
            final boolean removed = values.remove(key) != null;
            ttls.remove(key);
            return Mono.just(removed ? 1L : 0L);
        });
        when(redisTemplate.expire(anyString(), any(Duration.class))).thenAnswer(inv -> {
            ttls.put(inv.getArgument(0), inv.getArgument(1));
            return Mono.just(true);
        });
        when(setOps.add(anyString(), any(String[].class))).thenAnswer(inv -> {
            final String key = inv.getArgument(0);
            final Object[] args = inv.getArguments();
            final Set<String> target = sets.computeIfAbsent(key, k -> ConcurrentHashMap.newKeySet());
            long added = 0L;
            for (int i = 1; i < args.length; i++) {
                if (args[i] instanceof String member && target.add(member)) {
                    added++;
                }
            }
            return Mono.just(added);
        });
        when(setOps.remove(anyString(), any(Object[].class))).thenAnswer(inv -> {
            final String key = inv.getArgument(0);
            final Object[] args = inv.getArguments();
            final Set<String> target = sets.get(key);
            long removed = 0L;
            if (target != null) {
                for (int i = 1; i < args.length; i++) {
                    if (args[i] != null && target.remove(args[i].toString())) {
                        removed++;
                    }
                }
            }
            return Mono.just(removed);
        });
        when(setOps.members(anyString())).thenAnswer(inv -> {
            final Set<String> target = sets.getOrDefault(inv.getArgument(0), Set.of());
            return Flux.fromIterable(Set.copyOf(target));
        });
        when(setOps.size(anyString())).thenAnswer(inv -> {
            final Set<String> target = sets.getOrDefault(inv.getArgument(0), Set.of());
            return Mono.just((long) target.size());
        });
        when(zSetOps.add(anyString(), anyString(), anyDouble())).thenAnswer(inv -> {
            final String key = inv.getArgument(0);
            final String member = inv.getArgument(1);
            final double score = inv.getArgument(2);
            zsets.computeIfAbsent(key, k -> new ConcurrentHashMap<>()).put(member, score);
            return Mono.just(true);
        });
        when(zSetOps.remove(anyString(), any(Object[].class))).thenAnswer(inv -> {
            final String key = inv.getArgument(0);
            final Object[] args = inv.getArguments();
            final Map<String, Double> target = zsets.get(key);
            long removed = 0L;
            if (target != null) {
                for (int i = 1; i < args.length; i++) {
                    if (args[i] != null && target.remove(args[i].toString()) != null) {
                        removed++;
                    }
                }
            }
            return Mono.just(removed);
        });
        when(zSetOps.removeRangeByScore(anyString(), any(Range.class))).thenAnswer(inv -> {
            final String key = inv.getArgument(0);
            final Range<Double> range = inv.getArgument(1);
            final Map<String, Double> target = zsets.get(key);
            long removed = 0L;
            if (target != null) {
                final double max = range.getUpperBound().getValue().orElse(Double.POSITIVE_INFINITY);
                for (final var entry : Set.copyOf(target.entrySet())) {
                    if (entry.getValue() <= max) {
                        target.remove(entry.getKey());
                        removed++;
                    }
                }
            }
            return Mono.just(removed);
        });
        when(zSetOps.rangeByScore(anyString(), any(Range.class))).thenAnswer(inv -> {
            final String key = inv.getArgument(0);
            final Range<Double> range = inv.getArgument(1);
            final Map<String, Double> target = zsets.getOrDefault(key, Map.of());
            final double min = range.getLowerBound().getValue().orElse(Double.NEGATIVE_INFINITY);
            return Flux.fromIterable(target.entrySet().stream()
                .filter(e -> e.getValue() > min)
                .map(Map.Entry::getKey)
                .toList());
        });
        when(redisTemplate.scan(any(ScanOptions.class))).thenAnswer(inv -> {
            final String prefix = properties.getSessionKeyPrefix();
            return Flux.fromIterable(values.keySet().stream()
                .filter(k -> k.startsWith(prefix))
                .toList());
        });

        properties = new SseStreamProperties();
        properties.setSessionTtl(Duration.ofMinutes(30));
        properties.setSessionDisconnectTtl(Duration.ofMinutes(5));

        currentTime = new AtomicReference<>(Instant.parse("2026-01-01T12:00:00Z"));
        final Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(final java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentTime.get();
            }
        };

        store = new RedisSseSessionStore(
            redisTemplate,
            JsonMapper.builder().build(),
            properties,
            mutableClock,
            "sse-pod-1"
        );
    }

    @Test
    void opensAndPersistsNewSessionInRedisWithTtlAndPlayerIndex() {
        final Instant exp = Instant.parse("2026-01-01T13:00:00Z");

        final SseSession created = store.openOrResume(null, "player-1", "sub-1", "100-0", exp).block();

        assertNotNull(created);
        assertNotNull(created.sessionId());
        assertEquals("player-1", created.playerId());
        assertEquals("sub-1", created.subject());
        assertEquals("sse-pod-1", created.nodeId());
        assertEquals("100-0", created.lastEventId());
        assertEquals(SseSessionStatus.ACTIVE, created.status());
        assertEquals(currentTime.get(), created.connectedAt());
        assertEquals(exp, created.expiresAt());

        final String sessionKey = RedisStreams.SSE_SESSION_KEY_PREFIX + created.sessionId();
        final String playerKey = RedisStreams.SSE_PLAYER_SESSIONS_KEY_PREFIX + "player-1";
        assertTrue(values.containsKey(sessionKey));
        assertEquals(Duration.ofMinutes(30), ttls.get(sessionKey));
        assertTrue(sets.get(playerKey).contains(created.sessionId()));
        assertEquals(Duration.ofMinutes(30), ttls.get(playerKey));
    }

    @Test
    void resumesDisconnectedSessionOnDifferentPodUsingPersistedLastEventId() {
        final Instant exp1 = Instant.parse("2026-01-01T12:30:00Z");
        final SseSession opened = store.openOrResume(null, "player-1", "sub-1", "100-0", exp1).block();
        assertNotNull(opened);

        currentTime.set(Instant.parse("2026-01-01T12:01:00Z"));
        StepVerifier.create(store.recordEvent(opened.sessionId(), "250-0")).verifyComplete();

        currentTime.set(Instant.parse("2026-01-01T12:02:00Z"));
        StepVerifier.create(store.disconnect(opened.sessionId(), "player-1")).verifyComplete();

        assertFalse(sets.get(RedisStreams.SSE_PLAYER_SESSIONS_KEY_PREFIX + "player-1").contains(opened.sessionId()));
        assertEquals(Duration.ofMinutes(5), ttls.get(RedisStreams.SSE_SESSION_KEY_PREFIX + opened.sessionId()));

        final RedisSseSessionStore pod2Store = new RedisSseSessionStore(
            redisTemplate,
            JsonMapper.builder().build(),
            properties,
            Clock.fixed(Instant.parse("2026-01-01T12:03:00Z"), ZoneOffset.UTC),
            "sse-pod-2"
        );

        final Instant exp2 = Instant.parse("2026-01-01T13:00:00Z");
        final SseSession resumed = pod2Store.openOrResume(opened.sessionId(), "player-1", "sub-1", null, exp2).block();

        assertNotNull(resumed);
        assertEquals(opened.sessionId(), resumed.sessionId());
        assertEquals("sse-pod-2", resumed.nodeId());
        assertEquals("250-0", resumed.lastEventId());
        assertEquals(SseSessionStatus.ACTIVE, resumed.status());
        assertEquals(opened.connectedAt(), resumed.connectedAt());
        assertEquals(Instant.parse("2026-01-01T12:03:00Z"), resumed.lastActivityAt());
        assertEquals(exp2, resumed.expiresAt());
        assertTrue(sets.get(RedisStreams.SSE_PLAYER_SESSIONS_KEY_PREFIX + "player-1").contains(resumed.sessionId()));
    }

    @Test
    void explicitLastEventIdOverridesPersistedCursorOnResume() {
        final SseSession opened = store.openOrResume(null, "player-1", "sub-1", "100-0", null).block();
        assertNotNull(opened);
        StepVerifier.create(store.recordEvent(opened.sessionId(), "250-0")).verifyComplete();

        final SseSession resumed = store.openOrResume(opened.sessionId(), "player-1", "sub-1", "300-0", null).block();
        assertNotNull(resumed);
        assertEquals(opened.sessionId(), resumed.sessionId());
        assertEquals("300-0", resumed.lastEventId());
    }

    @Test
    void refusesToResumeAnotherPlayersSessionAndCreatesFreshSession() {
        final SseSession victimSession = store.openOrResume(null, "player-1", "sub-1", "999-0", null).block();
        assertNotNull(victimSession);

        final SseSession attackerSession = store.openOrResume(victimSession.sessionId(), "player-2", "sub-2", null, null).block();
        assertNotNull(attackerSession);
        assertNotEquals(victimSession.sessionId(), attackerSession.sessionId());
        assertEquals("player-2", attackerSession.playerId());
        assertEquals(null, attackerSession.lastEventId());

        final SseSession reloadedVictim = store.findById(victimSession.sessionId()).block();
        assertNotNull(reloadedVictim);
        assertEquals("player-1", reloadedVictim.playerId());
        assertEquals("999-0", reloadedVictim.lastEventId());
    }

    @Test
    void touchRefreshesActivityTimestampWithoutOverwritingLastEventId() {
        final SseSession opened = store.openOrResume(null, "player-1", "sub-1", "100-0", null).block();
        assertNotNull(opened);

        final Instant later = Instant.parse("2026-01-01T12:05:00Z");
        currentTime.set(later);
        StepVerifier.create(store.touch(opened.sessionId())).verifyComplete();

        final SseSession updated = store.findById(opened.sessionId()).block();
        assertNotNull(updated);
        assertEquals("100-0", updated.lastEventId());
        assertEquals(later, updated.lastActivityAt());
        assertEquals(SseSessionStatus.ACTIVE, updated.status());
    }

    @Test
    void findActiveByPlayerIdReturnsActiveSessionsAndPrunesStaleEntries() {
        final SseSession active = store.openOrResume(null, "player-1", "sub-1", "100-0", null).block();
        assertNotNull(active);
        sets.get(RedisStreams.SSE_PLAYER_SESSIONS_KEY_PREFIX + "player-1").add("expired-session-id");

        StepVerifier.create(store.findActiveByPlayerId("player-1"))
            .assertNext(session -> assertEquals(active.sessionId(), session.sessionId()))
            .verifyComplete();

        assertFalse(sets.get(RedisStreams.SSE_PLAYER_SESSIONS_KEY_PREFIX + "player-1").contains("expired-session-id"));
    }

    @Test
    void disconnectDeletesSessionImmediatelyWhenDisconnectTtlIsZero() {
        properties.setSessionDisconnectTtl(Duration.ZERO);
        final SseSession opened = store.openOrResume(null, "player-1", "sub-1", "100-0", null).block();
        assertNotNull(opened);

        StepVerifier.create(store.disconnect(opened.sessionId(), "player-1")).verifyComplete();

        assertFalse(values.containsKey(RedisStreams.SSE_SESSION_KEY_PREFIX + opened.sessionId()));
        assertFalse(sets.get(RedisStreams.SSE_PLAYER_SESSIONS_KEY_PREFIX + "player-1").contains(opened.sessionId()));
    }

    @Test
    void toleratesRedisErrorsDuringRecordEventTouchAndDisconnect() {
        when(valueOps.get(anyString())).thenReturn(Mono.error(new RuntimeException("redis down")));
        when(setOps.remove(anyString(), any(Object[].class))).thenReturn(Mono.error(new RuntimeException("redis down")));

        StepVerifier.create(store.findById("sess-1")).verifyComplete();
        StepVerifier.create(store.recordEvent("sess-1", "100-0")).verifyComplete();
        StepVerifier.create(store.touch("sess-1")).verifyComplete();
        StepVerifier.create(store.disconnect("sess-1", "player-1")).verifyComplete();
    }

    @Test
    void findAllScansAndDeserializesAllStoredSessions() {
        final SseSession active = store.openOrResume(null, "player-1", "sub-1", "100-0", null).block();
        final SseSession disconnected = store.openOrResume(null, "player-2", "sub-2", "200-0", null).block();
        assertNotNull(active);
        assertNotNull(disconnected);
        StepVerifier.create(store.disconnect(disconnected.sessionId(), "player-2")).verifyComplete();

        values.put(RedisStreams.SSE_SESSION_KEY_PREFIX + "corrupt", "{invalid-json");

        final var sessions = store.findAll().collectList().block();
        assertNotNull(sessions);
        assertEquals(2, sessions.size());
        assertTrue(sessions.stream().anyMatch(s -> s.sessionId().equals(active.sessionId())
            && s.status() == SseSessionStatus.ACTIVE));
        assertTrue(sessions.stream().anyMatch(s -> s.sessionId().equals(disconnected.sessionId())
            && s.status() == SseSessionStatus.DISCONNECTED));
    }

    @Test
    void findAllToleratesRedisScanErrors() {
        when(redisTemplate.scan(any(ScanOptions.class))).thenReturn(Flux.error(new RuntimeException("redis down")));

        StepVerifier.create(store.findAll()).verifyComplete();
    }

    @Test
    void findOnlinePlayerIdsReturnsDistinctActivePlayersOnly() {
        final SseSession p1Tab1 = store.openOrResume(null, "player-1", "sub-1", null, null).block();
        final SseSession p1Tab2 = store.openOrResume(null, "player-1", "sub-1", null, null).block();
        final SseSession p2 = store.openOrResume(null, "player-2", "sub-2", null, null).block();
        final SseSession p3 = store.openOrResume(null, "player-3", "sub-3", null, null).block();
        assertNotNull(p1Tab1);
        assertNotNull(p1Tab2);
        assertNotNull(p2);
        assertNotNull(p3);
        StepVerifier.create(store.disconnect(p3.sessionId(), "player-3")).verifyComplete();

        final var onlinePlayerIds = store.findOnlinePlayerIds().collectList().block();
        assertNotNull(onlinePlayerIds);
        assertEquals(2, onlinePlayerIds.size());
        assertEquals(Set.of("player-1", "player-2"), Set.copyOf(onlinePlayerIds));
        verify(redisTemplate, never()).scan(any(ScanOptions.class));
    }
}
