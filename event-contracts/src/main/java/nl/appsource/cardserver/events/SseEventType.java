package nl.appsource.cardserver.events;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Objects;

public enum SseEventType {

    GAME("game"),
    BOOM("boom"),
    USER("user"),
    MESSAGE("message"),
    PRESENCE("presence"),
    ONLINE_USERS("online_users"),
    RESYNC("resync"),
    HEARTBEAT("heartbeat");

    private final String value;

    SseEventType(final String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static SseEventType fromValue(final String value) {
        for (final SseEventType type : values()) {
            if (type.value.equalsIgnoreCase(value) || type.name().equalsIgnoreCase(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown SseEventType: " + value);
    }

    public static SseEventType fromEntityType(final EntityType entityType) {
        Objects.requireNonNull(entityType, "entityType must not be null");
        return switch (entityType) {
            case GAME -> GAME;
            case BOOM -> BOOM;
            case USER -> USER;
            case MESSAGE -> MESSAGE;
            case PRESENCE -> PRESENCE;
            case ONLINE_USERS -> ONLINE_USERS;
        };
    }

    public static SseEventType fromEnvelope(final EventEnvelope<?> envelope) {
        Objects.requireNonNull(envelope, "envelope must not be null");
        Objects.requireNonNull(envelope.operation(), "envelope.operation() must not be null");
        return switch (envelope.operation()) {
            case RESYNC -> RESYNC;
            case HEARTBEAT -> HEARTBEAT;
            case UPSERT, DELETE -> {
                if (envelope.entityType() == null) {
                    throw new IllegalArgumentException("entityType must not be null for operation " + envelope.operation());
                }
                yield fromEntityType(envelope.entityType());
            }
        };
    }

    @Override
    public String toString() {
        return value;
    }
}
