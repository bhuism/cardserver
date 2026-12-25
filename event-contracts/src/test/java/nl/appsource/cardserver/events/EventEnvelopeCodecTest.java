package nl.appsource.cardserver.events;

import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.GameEventType;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.OnlineUsersDto;
import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

class EventEnvelopeCodecTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final EventEnvelopeCodec envelopeCodec = new EventEnvelopeCodec(jsonMapper);
    private final GameEventCommandCodec commandCodec = new GameEventCommandCodec(jsonMapper);

    @Test
    void gameUpsertStreamRoundTrip() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final GameDto game = new GameDto(
            "game-1",
            99L,
            "p1",
            List.of("p1", "p2", "p3", "p4"),
            0,
            Suit.Spades,
            GameVariant.AMSTERDAMS,
            AiRisc.LOW,
            null,
            0,
            false,
            false,
            Map.of(),
            List.of(),
            Map.of(Card.As, 0),
            Set.of(),
            now,
            now
        );
        final EventEnvelope<GameDto> envelope = new EventEnvelope<>(
            "temp-id",
            EntityType.GAME,
            "game-1",
            OperationType.UPSERT,
            99L,
            game
        );

        final Map<String, String> fields = envelopeCodec.toStreamFields(envelope);
        final EventEnvelope<?> restored = envelopeCodec.fromStreamFields("1700000000000-0", fields);

        assertEquals("1700000000000-0", restored.eventId());
        assertEquals(EntityType.GAME, restored.entityType());
        assertEquals("game-1", restored.entityId());
        assertEquals(OperationType.UPSERT, restored.operation());
        assertEquals(99L, restored.version());
        final GameDto restoredPayload = assertInstanceOf(GameDto.class, restored.payload());
        assertEquals(game, restoredPayload);
    }

    @Test
    void deleteAndResyncEnvelopesHaveNullPayload() {
        final EventEnvelope<Void> deleteEnvelope = new EventEnvelope<>(
            "1-0",
            EntityType.BOOM,
            "boom-1",
            OperationType.DELETE,
            5L,
            null
        );
        final Map<String, String> deleteFields = envelopeCodec.toStreamFields(deleteEnvelope);
        final EventEnvelope<?> restoredDelete = envelopeCodec.fromStreamFields("1-0", deleteFields);
        assertEquals(OperationType.DELETE, restoredDelete.operation());
        assertNull(restoredDelete.payload());

        final EventEnvelope<Void> resyncEnvelope = EventEnvelope.resync("2-0", "evicted-last-event-id");
        final String json = envelopeCodec.toJson(resyncEnvelope);
        final EventEnvelope<?> restoredResync = envelopeCodec.fromJson(json);
        assertEquals(OperationType.RESYNC, restoredResync.operation());
        assertEquals("evicted-last-event-id", restoredResync.entityId());
        assertNull(restoredResync.payload());

        final EventEnvelope<Void> heartbeatEnvelope = EventEnvelope.heartbeat();
        final EventEnvelope<?> restoredHeartbeat = envelopeCodec.fromJson(envelopeCodec.toJson(heartbeatEnvelope));
        assertEquals(OperationType.HEARTBEAT, restoredHeartbeat.operation());
        assertNull(restoredHeartbeat.eventId());
        assertNull(restoredHeartbeat.entityType());
        assertNull(restoredHeartbeat.entityId());
        assertEquals(0L, restoredHeartbeat.version());
        assertNull(restoredHeartbeat.payload());
    }

    @Test
    void boomAndMessageEnvelopesRoundTrip() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final BoomDto boom = new BoomDto("boom-1", 3L, "p1", List.of("p1", "p2", "p3", "p4"), List.of("game-1"), 0, GameVariant.ROTTERDAMS, AiRisc.MEDIUM, now, now);
        final EventEnvelope<BoomDto> boomEnv = new EventEnvelope<>("3-0", EntityType.BOOM, "boom-1", OperationType.UPSERT, 3L, boom);
        final EventEnvelope<?> restoredBoom = envelopeCodec.fromJson(envelopeCodec.toJson(boomEnv));
        assertEquals(boom, assertInstanceOf(BoomDto.class, restoredBoom.payload()));

        final UserMessageDto msg = new UserMessageDto("p1", Set.of("p2", "p3"), "Hello!");
        final EventEnvelope<UserMessageDto> msgEnv = new EventEnvelope<>("4-0", EntityType.MESSAGE, "msg-1", OperationType.UPSERT, 0L, msg);
        final EventEnvelope<?> restoredMsg = envelopeCodec.fromStreamFields("4-0", envelopeCodec.toStreamFields(msgEnv));
        assertEquals(msg, assertInstanceOf(UserMessageDto.class, restoredMsg.payload()));

        final EventEnvelope<PresenceDto> presenceEnv = EventEnvelope.presence("5-0", "p1", true);
        final EventEnvelope<?> restoredPresence = envelopeCodec.fromStreamFields("5-0", envelopeCodec.toStreamFields(presenceEnv));
        assertEquals(EntityType.PRESENCE, restoredPresence.entityType());
        assertEquals("p1", restoredPresence.entityId());
        assertEquals(new PresenceDto("p1", true), assertInstanceOf(PresenceDto.class, restoredPresence.payload()));

        final EventEnvelope<OnlineUsersDto> onlineUsersEnv = EventEnvelope.onlineUsers(Set.of("p1", "p2"));
        final EventEnvelope<?> restoredOnlineUsers = envelopeCodec.fromJson(envelopeCodec.toJson(onlineUsersEnv));
        assertEquals(EntityType.ONLINE_USERS, restoredOnlineUsers.entityType());
        assertNull(restoredOnlineUsers.eventId());
        assertEquals(new OnlineUsersDto(Set.of("p1", "p2")), assertInstanceOf(OnlineUsersDto.class, restoredOnlineUsers.payload()));
    }

    @Test
    void gameEventCommandCodecRoundTrip() {
        final GameEventCommand cmd = new GameEventCommand(
            UUID.randomUUID(),
            "game-1",
            "p1",
            GameEventType.SAY,
            null,
            Boolean.TRUE,
            500L
        );
        final Map<String, String> fields = commandCodec.toStreamFields(cmd);
        final GameEventCommand restored = commandCodec.fromStreamFields(fields);
        assertEquals(cmd, restored);
    }
}
