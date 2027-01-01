package nl.appsource.cardserver.events;

import nl.appsource.cardserver.contracts.model.OnlineUsersDto;
import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SseEventContractTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void sseEventTypeJsonRoundTripAndParsing() {
        for (final SseEventType type : SseEventType.values()) {
            final String json = jsonMapper.writeValueAsString(type);
            assertEquals("\"" + type.getValue() + "\"", json);
            assertEquals(type, jsonMapper.readValue(json, SseEventType.class));
            assertEquals(type, SseEventType.fromValue(type.getValue()));
            assertEquals(type, SseEventType.fromValue(type.name()));
        }
        assertThrows(IllegalArgumentException.class, () -> SseEventType.fromValue("unknown"));
    }

    @Test
    void fromEntityTypeCoversAllEntityTypes() {
        assertEquals(SseEventType.GAME, SseEventType.fromEntityType(EntityType.GAME));
        assertEquals(SseEventType.BOOM, SseEventType.fromEntityType(EntityType.BOOM));
        assertEquals(SseEventType.USER, SseEventType.fromEntityType(EntityType.USER));
        assertEquals(SseEventType.MESSAGE, SseEventType.fromEntityType(EntityType.MESSAGE));
        assertEquals(SseEventType.PRESENCE, SseEventType.fromEntityType(EntityType.PRESENCE));
        assertEquals(SseEventType.ONLINE_USERS, SseEventType.fromEntityType(EntityType.ONLINE_USERS));
    }

    @Test
    void fromEnvelopeMapsAllOperationsAndEntityTypes() {
        final SseEvent<Void> heartbeat = SseEvent.fromEnvelope(EventEnvelope.heartbeat());
        assertNull(heartbeat.id());
        assertEquals(SseEventType.HEARTBEAT, heartbeat.event());
        assertEquals(OperationType.HEARTBEAT, heartbeat.data().operation());

        final SseEvent<Void> resync = SseEvent.fromEnvelope(EventEnvelope.resync("10-0", "evicted-last-event-id"));
        assertEquals("10-0", resync.id());
        assertEquals(SseEventType.RESYNC, resync.event());
        assertEquals(OperationType.RESYNC, resync.data().operation());

        final SseEvent<PresenceDto> presence = SseEvent.fromEnvelope(EventEnvelope.presence("11-0", "p1", true));
        assertEquals("11-0", presence.id());
        assertEquals(SseEventType.PRESENCE, presence.event());
        assertEquals(OperationType.UPSERT, presence.data().operation());

        final SseEvent<OnlineUsersDto> onlineUsers = SseEvent.fromEnvelope(EventEnvelope.onlineUsers(Set.of("p1")));
        assertNull(onlineUsers.id());
        assertEquals(SseEventType.ONLINE_USERS, onlineUsers.event());
        assertEquals(OperationType.UPSERT, onlineUsers.data().operation());

        final EventEnvelope<Void> deleteGame = new EventEnvelope<>("12-0", EntityType.GAME, "game-1", OperationType.DELETE, 5L, null);
        final SseEvent<Void> deleteEvent = SseEvent.fromEnvelope(deleteGame);
        assertEquals("12-0", deleteEvent.id());
        assertEquals(SseEventType.GAME, deleteEvent.event());
        assertEquals(OperationType.DELETE, deleteEvent.data().operation());

        final EventEnvelope<UserMessageDto> message = new EventEnvelope<>(
            "13-0",
            EntityType.MESSAGE,
            "msg-1",
            OperationType.UPSERT,
            0L,
            new UserMessageDto("p1", Set.of("p2"), "hi")
        );
        final SseEvent<UserMessageDto> messageEvent = SseEvent.fromEnvelope(message);
        assertEquals(SseEventType.MESSAGE, messageEvent.event());
        final JsonNode serialized = jsonMapper.readTree(jsonMapper.writeValueAsString(messageEvent));
        assertEquals("13-0", serialized.get("id").asText());
        assertEquals("message", serialized.get("event").asText());
        assertEquals("UPSERT", serialized.get("data").get("operation").asText());
        assertEquals("MESSAGE", serialized.get("data").get("entityType").asText());
    }

    @Test
    void rejectsInvalidEnvelopes() {
        assertThrows(
            NullPointerException.class,
            () -> new EventEnvelope<>("1-0", EntityType.GAME, "g1", null, 0L, null)
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> SseEvent.fromEnvelope(new EventEnvelope<>("1-0", null, "g1", OperationType.DELETE, 0L, null))
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> SseEvent.fromEnvelope(new EventEnvelope<>("1-0", null, "g1", OperationType.UPSERT, 0L, null))
        );
    }
}
