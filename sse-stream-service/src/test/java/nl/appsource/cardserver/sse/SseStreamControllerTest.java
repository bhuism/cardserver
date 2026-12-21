package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import org.junit.jupiter.api.Test;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.oauth2.jwt.Jwt;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

        final SseStreamController controller = new SseStreamController(
            source,
            new SseEventFilterAndSanitizer(),
            new JwtClaimExtractor("sub"),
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

        final SseStreamController controller = new SseStreamController(
            source,
            new SseEventFilterAndSanitizer(),
            new JwtClaimExtractor("sub"),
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
}
