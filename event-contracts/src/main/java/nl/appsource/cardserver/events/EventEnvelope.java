package nl.appsource.cardserver.events;

public record EventEnvelope<T>(
    String eventId,
    EntityType entityType,
    String entityId,
    OperationType operation,
    long version,
    T payload
) {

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
}
