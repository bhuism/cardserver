package nl.appsource.cardserver.events;

import nl.appsource.cardserver.contracts.model.OnlineUsersDto;
import nl.appsource.cardserver.contracts.model.PresenceDto;

import java.util.Objects;
import java.util.Set;

public record EventEnvelope<T>(
    String eventId,
    EntityType entityType,
    String entityId,
    OperationType operation,
    long version,
    T payload
) {

    public EventEnvelope {
        Objects.requireNonNull(operation, "operation must not be null");
    }

    public EventEnvelope<T> withEventId(final String newEventId) {
        return new EventEnvelope<>(newEventId, entityType, entityId, operation, version, payload);
    }

    public <R> EventEnvelope<R> withPayload(final R newPayload) {
        return new EventEnvelope<>(eventId, entityType, entityId, operation, version, newPayload);
    }

    public static EventEnvelope<Void> resync(final String eventId, final String reason) {
        return new EventEnvelope<>(eventId, null, reason, OperationType.RESYNC, 0L, null);
    }

    public static EventEnvelope<Void> heartbeat() {
        return new EventEnvelope<>(null, null, null, OperationType.HEARTBEAT, 0L, null);
    }

    public static EventEnvelope<PresenceDto> presence(final String eventId, final String userId, final boolean online) {
        return new EventEnvelope<>(eventId, EntityType.PRESENCE, userId, OperationType.UPSERT, 0L, new PresenceDto(userId, online));
    }

    public static EventEnvelope<OnlineUsersDto> onlineUsers(final Set<String> userIds) {
        return new EventEnvelope<>(null, EntityType.ONLINE_USERS, null, OperationType.UPSERT, 0L, new OnlineUsersDto(userIds));
    }
}
