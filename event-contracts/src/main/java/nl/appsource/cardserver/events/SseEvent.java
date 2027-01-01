package nl.appsource.cardserver.events;

import java.util.Objects;

public record SseEvent<T>(
    String id,
    SseEventType event,
    EventEnvelope<T> data
) {

    public SseEvent {
        Objects.requireNonNull(event, "event must not be null");
        Objects.requireNonNull(data, "data must not be null");
    }

    public static <T> SseEvent<T> fromEnvelope(final EventEnvelope<T> envelope) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        return new SseEvent<>(envelope.eventId(), SseEventType.fromEnvelope(envelope), envelope);
    }
}
