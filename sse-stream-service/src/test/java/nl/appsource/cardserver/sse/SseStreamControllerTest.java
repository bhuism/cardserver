package nl.appsource.cardserver.sse;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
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
    void emits20sHeartbeatsAndClosesCleanlyBeforeJwtExpiry() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final SseStreamProperties properties = new SseStreamProperties();
        properties.setHeartbeatInterval(Duration.ofSeconds(20));
        properties.setJwtExpiryBuffer(Duration.ofSeconds(10));

        final EventEnvelope<Void> resyncEvent = EventEnvelope.resync("100-0", "evicted-last-event-id");
        final StreamEventSource source = lastId -> Flux.concat(Flux.just(resyncEvent), Flux.never());

        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseStreamController controller = new SseStreamController(
            source,
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            properties,
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("p0")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(55))
            .build();

        StepVerifier.withVirtualTime(() -> controller.streamEvents("1-0", jwt))
            .assertNext((final ServerSentEvent<EventEnvelope<?>> sse) -> {
                assertEquals("resync", sse.event());
                assertEquals("100-0", sse.id());
                assertEquals(OperationType.RESYNC, sse.data().operation());
            })
            .assertNext(sse -> assertEquals("heartbeat", sse.comment()))
            .thenAwait(Duration.ofSeconds(20))
            .assertNext(sse -> assertEquals("heartbeat", sse.comment()))
            .thenAwait(Duration.ofSeconds(20))
            .assertNext(sse -> assertEquals("heartbeat", sse.comment()))
            .thenAwait(Duration.ofSeconds(5))
            .verifyComplete();
    }

    @Test
    void replaysEventsWhenLastEventIdProvided() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        final SseStreamProperties properties = new SseStreamProperties();
        final EventEnvelope<Void> deleteEvent = new EventEnvelope<>("200-0", EntityType.GAME, "game-1", OperationType.DELETE, 9L, null);
        final StreamEventSource source = lastId -> "150-0".equals(lastId) ? Flux.just(deleteEvent) : Flux.empty();

        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        final SseStreamController controller = new SseStreamController(
            source,
            new SseEventFilterAndSanitizer(),
            claimExtractor,
            jwt -> Mono.just(claimExtractor.extractPlayerId(jwt)),
            properties,
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("p0")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(120))
            .build();

        StepVerifier.create(controller.streamEvents("150-0", jwt).take(1))
            .assertNext(sse -> {
                assertEquals("game", sse.event());
                assertEquals("200-0", sse.id());
                assertEquals(OperationType.DELETE, sse.data().operation());
            })
            .verifyComplete();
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
            new SseStreamProperties(),
            fixedClock
        );

        final Jwt jwt = Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .subject("kc-sub-1")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(120))
            .build();

        StepVerifier.create(controller.streamEvents(null, jwt).take(1))
            .assertNext(sse -> {
                assertEquals("message", sse.event());
                assertEquals("300-0", sse.id());
            })
            .verifyComplete();
    }

    @Test
    @SuppressWarnings("unchecked")
    void resolvesSubjectViaQueryServiceFallbackWhenRedisHashIsEmpty() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveHashOperations<String, Object, Object> hashOps = mock(ReactiveHashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        when(hashOps.get(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-miss")).thenReturn(Mono.empty());

        final ExchangeFunction exchangeFunction = request -> {
            assertEquals("http://query-service:8082/api/v1/users/me", request.url().toString());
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
            MockServerHttpRequest.get("/actuator/health").build()
        );
        StepVerifier.create(filter.filter(otherExchange, ex -> Mono.empty())).verifyComplete();
        assertNull(otherExchange.getResponse().getHeaders().getFirst(SseResponseHeadersWebFilter.X_ACCEL_BUFFERING_HEADER));
    }
}
