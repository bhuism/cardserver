package nl.appsource.cardserver.contracts.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum GameEventType {

    PLAY_CARD("play_card"),
    OPEN_LAST_TRICK("open_last_trick"),
    CLOSE_LAST_TRICK("close_last_trick"),
    CLAIM_ROEM("claim_roem"),
    SAY("say"),
    CLAIM_VERZAKEN("claim_verzaken");

    private final String value;

    GameEventType(final String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static GameEventType fromValue(final String value) {
        for (final GameEventType type : values()) {
            if (type.value.equalsIgnoreCase(value) || type.name().equalsIgnoreCase(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown GameEventType: " + value);
    }

    @Override
    public String toString() {
        return value;
    }
}
