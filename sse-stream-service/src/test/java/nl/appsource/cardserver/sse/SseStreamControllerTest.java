package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.contracts.model.OnlineUsersDto;
import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.contracts.model.SseSessionDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import nl.appsource.cardserver.security.PlayerIdResolver;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveHashOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpResponse;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SseStreamControllerTest {

    @Test
    void detectsEvictedStreamIdsAccurately() {
        assertTrue(RedisStreamTailer.isEvicted("1700000000000-0", "1700000000001-0"));
        assertTrue(RedisStreamTailer.isEvicted("1700000000000-0", "1700000000000-1"));
        assertFalse(RedisStreamTailer.isEvicted("1700000000000-1", "1700000000000-1"));
        assertFalse(RedisStreamTailer.isEvicted("1700000000002-0", "1700000000001-0"));
    }

    @Test
    void emits5sHeartbeatsAndClosesCleanlyBeforeJwtExpiry() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final SseStreamProperties properties = new SseStreamProperties();
        assertEquals(Duration.ofSeconds(5), properties.getHeartbeatInterval());
        properties.setJwtExpiryBuffer(Duration.ofSeconds(10));

        final EventEnvelope<Void> resyncEvent = EventEnvelope.resync("100-0", "evicted-last-event-id");
        final StreamEventSource source = lastId -> Flux.concat(Flux.just(resyncEvent), Flux.never());

        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseSessionStore sessionStore = passthroughSessionStore(fixedClock);
        final SseStreamController controller = new SseStreamController(
            source,
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            sessionStore,
            properties,
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("p0")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(22))
            .build();

        final MockServerHttpResponse response = new MockServerHttpResponse();
        StepVerifier.withVirtualTime(() -> controller.streamEvents("1-0", null, jwt, response))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .assertNext(sse -> assertOnlineUsersEvent(sse, Set.of("p0")))
            .assertNext((final ServerSentEvent<EventEnvelope<?>> sse) -> {
                assertEquals("resync", sse.event());
                assertEquals("100-0", sse.id());
                assertEquals(OperationType.RESYNC, sse.data().operation());
            })
            .thenAwait(Duration.ofSeconds(5))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .thenAwait(Duration.ofSeconds(5))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .thenAwait(Duration.ofSeconds(2))
            .verifyComplete();

        assertEquals("session-p0", response.getHeaders().getFirst(SseStreamController.SSE_SESSION_ID_HEADER));
        verify(sessionStore).recordEvent("session-p0", "100-0");
        verify(sessionStore, times(2)).touch("session-p0");
        verify(sessionStore).disconnect("session-p0", "p0");
    }

    @Test
    void sendsHeartbeatDirectlyUponNewConnection() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseSessionStore sessionStore = passthroughSessionStore(fixedClock);
        final SseStreamController controller = new SseStreamController(
            lastId -> Flux.never(),
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            sessionStore,
            new SseStreamProperties(),
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("p0")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(120))
            .build();

        final MockServerHttpResponse response = new MockServerHttpResponse();
        StepVerifier.create(controller.streamEvents(null, null, jwt, response).take(1))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .verifyComplete();

        assertEquals("session-p0", response.getHeaders().getFirst(SseStreamController.SSE_SESSION_ID_HEADER));
        verify(sessionStore, never()).touch("session-p0");
        verify(sessionStore).disconnect("session-p0", "p0");
    }

    private static void assertHeartbeatEvent(final ServerSentEvent<EventEnvelope<?>> sse) {
        assertEquals("heartbeat", sse.event());
        assertNull(sse.id());
        assertNull(sse.comment());
        assertNotNull(sse.data());
        assertEquals(OperationType.HEARTBEAT, sse.data().operation());
        assertNull(sse.data().eventId());
        assertNull(sse.data().entityType());
        assertNull(sse.data().entityId());
        assertEquals(0L, sse.data().version());
        assertNull(sse.data().payload());
    }

    private static void assertOnlineUsersEvent(final ServerSentEvent<EventEnvelope<?>> sse, final Set<String> expectedUserIds) {
        assertEquals("online_users", sse.event());
        assertNull(sse.id());
        assertNotNull(sse.data());
        assertEquals(EntityType.ONLINE_USERS, sse.data().entityType());
        assertEquals(OperationType.UPSERT, sse.data().operation());
        final OnlineUsersDto payload = assertInstanceOf(OnlineUsersDto.class, sse.data().payload());
        assertEquals(expectedUserIds, payload.userIds());
    }

    @Test
    void replaysEventsWhenLastEventIdProvided() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final SseStreamProperties properties = new SseStreamProperties();
        final EventEnvelope<Void> deleteEvent = new EventEnvelope<>("200-0", EntityType.GAME, "game-1", OperationType.DELETE, 9L, null);
        final StreamEventSource source = lastId -> "150-0".equals(lastId) ? Flux.just(deleteEvent) : Flux.empty();

        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseSessionStore sessionStore = passthroughSessionStore(fixedClock);
        final SseStreamController controller = new SseStreamController(
            source,
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            sessionStore,
            properties,
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("p0")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(120))
            .build();

        StepVerifier.create(controller.streamEvents("150-0", null, jwt, new MockServerHttpResponse()).take(3))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .assertNext(sse -> assertOnlineUsersEvent(sse, Set.of("p0")))
            .assertNext(sse -> {
                assertEquals("game", sse.event());
                assertEquals("200-0", sse.id());
                assertEquals(OperationType.DELETE, sse.data().operation());
            })
            .verifyComplete();

        verify(sessionStore).recordEvent("session-p0", "200-0");
        verify(sessionStore).disconnect("session-p0", "p0");
    }

    @Test
    void resumesSessionFromPersistedLastEventIdWhenHeaderOmitted() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final SseSessionStore sessionStore = mock(SseSessionStore.class);
        final SseSession resumedSession = new SseSession(
            "persisted-session-1",
            "p0",
            "p0",
            "pod-2",
            "150-0",
            now.minusSeconds(60),
            now,
            now.plusSeconds(120),
            SseSessionStatus.ACTIVE
        );
        when(sessionStore.openOrResume(eq("persisted-session-1"), eq("p0"), eq("p0"), eq(null), any()))
            .thenReturn(Mono.just(resumedSession));
        when(sessionStore.recordEvent("persisted-session-1", "200-0")).thenReturn(Mono.empty());
        when(sessionStore.touch("persisted-session-1")).thenReturn(Mono.empty());
        when(sessionStore.disconnect("persisted-session-1", "p0")).thenReturn(Mono.empty());

        final AtomicReference<String> requestedCursor = new AtomicReference<>();
        final EventEnvelope<Void> deleteEvent = new EventEnvelope<>("200-0", EntityType.GAME, "game-1", OperationType.DELETE, 9L, null);
        final StreamEventSource source = lastId -> {
            requestedCursor.set(lastId);
            return Flux.just(deleteEvent);
        };

        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseStreamController controller = new SseStreamController(
            source,
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            sessionStore,
            new SseStreamProperties(),
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("p0")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(120))
            .build();

        final MockServerHttpResponse response = new MockServerHttpResponse();
        StepVerifier.create(controller.streamEvents(null, "persisted-session-1", jwt, response).take(3))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .assertNext(sse -> assertOnlineUsersEvent(sse, Set.of("p0")))
            .assertNext(sse -> assertEquals("200-0", sse.id()))
            .verifyComplete();

        assertEquals("150-0", requestedCursor.get());
        assertEquals("persisted-session-1", response.getHeaders().getFirst(SseStreamController.SSE_SESSION_ID_HEADER));
        verify(sessionStore).recordEvent("persisted-session-1", "200-0");
        verify(sessionStore).disconnect("persisted-session-1", "p0");
    }

    @Test
    void continuesStreamingWithEphemeralSessionWhenRedisSessionOpenFails() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final SseSessionStore sessionStore = mock(SseSessionStore.class);
        when(sessionStore.openOrResume(any(), any(), any(), any(), any()))
            .thenReturn(Mono.error(new RuntimeException("redis unavailable")));
        when(sessionStore.recordEvent(any(), any())).thenReturn(Mono.empty());
        when(sessionStore.touch(any())).thenReturn(Mono.empty());
        when(sessionStore.disconnect(any(), any())).thenReturn(Mono.empty());

        final EventEnvelope<Void> deleteEvent = new EventEnvelope<>("200-0", EntityType.GAME, "game-1", OperationType.DELETE, 9L, null);
        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseStreamController controller = new SseStreamController(
            lastId -> Flux.just(deleteEvent),
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            sessionStore,
            new SseStreamProperties(),
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("p0")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(120))
            .build();

        final MockServerHttpResponse response = new MockServerHttpResponse();
        StepVerifier.create(controller.streamEvents("150-0", null, jwt, response).take(3))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .assertNext(sse -> assertOnlineUsersEvent(sse, Set.of("p0")))
            .assertNext(sse -> assertEquals("200-0", sse.id()))
            .verifyComplete();

        assertNotNull(response.getHeaders().getFirst(SseStreamController.SSE_SESSION_ID_HEADER));
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesSubjectToCouchbaseUserIdViaRedisAndFiltersEventsAccordingly() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveHashOperations<String, Object, Object> hashOps = mock(ReactiveHashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        when(hashOps.get(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-1")).thenReturn(Mono.just("cb-user-1"));

        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final PlayerIdResolver resolver = new RedisPlayerIdResolver(redisTemplate, claimExtractor);

        final EventEnvelope<UserMessageDto> messageEvent = new EventEnvelope<>(
            "300-0",
            EntityType.MESSAGE,
            "msg-1",
            OperationType.UPSERT,
            0L,
            new UserMessageDto("sender-1", Set.of("cb-user-1"), "hello")
        );
        final StreamEventSource source = lastId -> Flux.just(messageEvent);

        final SseStreamController controller = new SseStreamController(
            source,
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            resolver,
            passthroughSessionStore(fixedClock),
            new SseStreamProperties(),
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("kc-sub-1")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(120))
            .build();

        StepVerifier.create(controller.streamEvents(null, null, jwt, new MockServerHttpResponse()).take(3))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .assertNext(sse -> assertOnlineUsersEvent(sse, Set.of("cb-user-1")))
            .assertNext(sse -> {
                assertEquals("message", sse.event());
                assertEquals("300-0", sse.id());
            })
            .verifyComplete();
    }

    private static SseSessionStore passthroughSessionStore(final Clock clock) {
        final SseSessionStore store = mock(SseSessionStore.class);
        when(store.openOrResume(any(), any(), any(), any(), any())).thenAnswer(inv -> {
            final String requestedSessionId = inv.getArgument(0);
            final String playerId = inv.getArgument(1);
            final String subject = inv.getArgument(2);
            final String lastEventId = inv.getArgument(3);
            final Instant expiresAt = inv.getArgument(4);
            final String sessionId = requestedSessionId != null ? requestedSessionId : "session-" + playerId;
            return Mono.just(new SseSession(
                sessionId,
                playerId,
                subject,
                "test-node",
                lastEventId,
                clock.instant(),
                clock.instant(),
                expiresAt,
                SseSessionStatus.ACTIVE
            ));
        });
        when(store.recordEvent(any(), any())).thenReturn(Mono.empty());
        when(store.touch(any())).thenReturn(Mono.empty());
        when(store.disconnect(any(), any())).thenReturn(Mono.empty());
        when(store.findOnlinePlayerIds()).thenReturn(Flux.empty());
        when(store.findActiveByPlayerId(any())).thenReturn(Flux.empty());
        return store;
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesSubjectViaQueryServiceFallbackWhenRedisHashIsEmpty() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveHashOperations<String, Object, Object> hashOps = mock(ReactiveHashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        when(hashOps.get(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-miss")).thenReturn(Mono.empty());

        final ExchangeFunction exchangeFunction = request -> {
            assertEquals("http://query-service:8082/api/v1/users/kc-sub-miss", request.url().toString());
            assertEquals("Bearer my-jwt-token", request.headers().getFirst(HttpHeaders.AUTHORIZATION));
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body("{\"id\":\"legacy-cb-doc-id\",\"subject\":\"kc-sub-miss\"}")
                .build());
        };

        final SseStreamProperties properties = new SseStreamProperties();
        properties.setQueryServiceUrl("http://query-service:8082");

        final RedisPlayerIdResolver resolver = new RedisPlayerIdResolver(
            redisTemplate,
            new JwtClaimExtractor("sub"),
            properties,
            WebClient.builder().exchangeFunction(exchangeFunction)
        );

        final Jwt jwt = Jwt.withTokenValue("my-jwt-token")
            .header("alg", "RS256")
            .subject("kc-sub-miss")
            .build();

        StepVerifier.create(resolver.resolvePlayerId(jwt))
            .expectNext("legacy-cb-doc-id")
            .verifyComplete();
    }

    @Test
    void setsAntiBufferingHeadersOnSseEndpointOnly() {
        final SseResponseHeadersWebFilter filter = new SseResponseHeadersWebFilter();

        final MockServerWebExchange sseExchange = MockServerWebExchange.from(
            MockServerHttpRequest.get(SseStreamApi.PATH_STREAM_EVENTS).build()
        );
        StepVerifier.create(filter.filter(sseExchange, ex -> Mono.empty())).verifyComplete();
        assertEquals("no", sseExchange.getResponse().getHeaders().getFirst(SseResponseHeadersWebFilter.X_ACCEL_BUFFERING_HEADER));
        assertEquals("no-cache", sseExchange.getResponse().getHeaders().getCacheControl());

        final MockServerWebExchange otherExchange = MockServerWebExchange.from(
            MockServerHttpRequest.get(SseStreamApi.PATH_GET_SSE_SESSIONS).build()
        );
        StepVerifier.create(filter.filter(otherExchange, ex -> Mono.empty())).verifyComplete();
        assertNull(otherExchange.getResponse().getHeaders().getFirst(SseResponseHeadersWebFilter.X_ACCEL_BUFFERING_HEADER));
    }

    @Test
    void getSseSessionsSortsActiveFirstThenByLastActivityDescending() {
        final Instant base = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(base, ZoneOffset.UTC);
        final SseSessionStore store = mock(SseSessionStore.class);
        when(store.findAll()).thenReturn(Flux.just(
            new SseSession("s-disc", "p1", "sub1", "pod-1", "1-0", base, base.plusSeconds(30), null, SseSessionStatus.DISCONNECTED),
            new SseSession("s-older", "p2", "sub2", "pod-1", "2-0", base, base.plusSeconds(10), null, SseSessionStatus.ACTIVE),
            new SseSession("s-newer", "p3", "sub3", "pod-2", "3-0", base, base.plusSeconds(20), null, SseSessionStatus.ACTIVE)
        ));

        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseStreamController controller = new SseStreamController(
            lastId -> Flux.empty(),
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            store,
            new SseStreamProperties(),
            fixedClock
        );

        final Jwt adminJwt = Jwt.withTokenValue("tok")
            .header("alg", "RS256")
            .subject("YqI3QttWmwRKgyTIX9Idok1admqp")
            .build();

        StepVerifier.create(controller.getSseSessions(adminJwt))
            .assertNext((final SseSessionDto dto) -> {
                assertEquals("s-newer", dto.sessionId());
                assertEquals(nl.appsource.cardserver.contracts.model.SseSessionStatus.ACTIVE, dto.status());
            })
            .assertNext((final SseSessionDto dto) -> assertEquals("s-older", dto.sessionId()))
            .assertNext((final SseSessionDto dto) -> {
                assertEquals("s-disc", dto.sessionId());
                assertEquals(nl.appsource.cardserver.contracts.model.SseSessionStatus.DISCONNECTED, dto.status());
            })
            .verifyComplete();

        final Jwt nonAdminJwt = Jwt.withTokenValue("tok")
            .header("alg", "RS256")
            .subject("regular-player")
            .build();

        StepVerifier.create(controller.getSseSessions(nonAdminJwt))
            .expectError(nl.appsource.cardserver.webflux.ForbiddenException.class)
            .verify();
    }

    @Test
    void publishesOnlineAndOfflinePresenceAndEmitsInitialOnlineUsersSnapshot() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final SseSessionStore sessionStore = passthroughSessionStore(fixedClock);
        when(sessionStore.findOnlinePlayerIds()).thenReturn(Flux.just("friend-1", "p0"));
        when(sessionStore.findActiveByPlayerId("p0")).thenReturn(Flux.empty());

        final PresenceEventPublisher presencePublisher = mock(PresenceEventPublisher.class);
        when(presencePublisher.publishPresence(any(), any(Boolean.class))).thenReturn(Mono.empty());

        final EventEnvelope<PresenceDto> livePresence = EventEnvelope.presence("400-0", "friend-2", true);
        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseStreamController controller = new SseStreamController(
            lastId -> Flux.just(livePresence),
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            sessionStore,
            presencePublisher,
            new SseStreamProperties(),
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("p0")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(120))
            .build();

        StepVerifier.create(controller.streamEvents(null, null, jwt, new MockServerHttpResponse()).take(3))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .assertNext(sse -> assertOnlineUsersEvent(sse, Set.of("friend-1", "p0")))
            .assertNext(sse -> {
                assertEquals("presence", sse.event());
                assertEquals("400-0", sse.id());
                assertEquals(new PresenceDto("friend-2", true), assertInstanceOf(PresenceDto.class, sse.data().payload()));
            })
            .verifyComplete();

        verify(presencePublisher).publishPresence("p0", true);
        verify(presencePublisher).publishPresence("p0", false);
    }

    @Test
    void doesNotPublishOfflinePresenceWhenAnotherActiveSessionRemains() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final SseSession otherActiveSession = new SseSession(
            "other-tab-session",
            "p0",
            "p0",
            "pod-2",
            null,
            now,
            now,
            now.plusSeconds(120),
            SseSessionStatus.ACTIVE
        );
        final SseSessionStore sessionStore = passthroughSessionStore(fixedClock);
        when(sessionStore.findOnlinePlayerIds()).thenReturn(Flux.just("p0"));
        when(sessionStore.findActiveByPlayerId("p0")).thenReturn(Flux.just(otherActiveSession));

        final PresenceEventPublisher presencePublisher = mock(PresenceEventPublisher.class);
        when(presencePublisher.publishPresence(any(), any(Boolean.class))).thenReturn(Mono.empty());

        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseStreamController controller = new SseStreamController(
            lastId -> Flux.never(),
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            sessionStore,
            presencePublisher,
            new SseStreamProperties(),
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("p0")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(120))
            .build();

        StepVerifier.create(controller.streamEvents(null, null, jwt, new MockServerHttpResponse()).take(2))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .assertNext(sse -> assertOnlineUsersEvent(sse, Set.of("p0")))
            .verifyComplete();

        verify(presencePublisher).publishPresence("p0", true);
        verify(presencePublisher, never()).publishPresence("p0", false);
    }

    @Test
    void shutdownCompletesActiveSseStreamsCleanly() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final SseSessionStore sessionStore = passthroughSessionStore(fixedClock);
        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseStreamController controller = new SseStreamController(
            lastId -> Flux.never(),
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            sessionStore,
            new SseStreamProperties(),
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("p0")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(120))
            .build();

        StepVerifier.create(controller.streamEvents(null, null, jwt, new MockServerHttpResponse()))
            .assertNext(SseStreamControllerTest::assertHeartbeatEvent)
            .assertNext(sse -> assertOnlineUsersEvent(sse, Set.of("p0")))
            .then(controller::shutdown)
            .verifyComplete();

        verify(sessionStore).disconnect("session-p0", "p0");
    }
}
