package nl.appsource.cardserver.contracts.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum GameVariant {

    AMSTERDAMS("amsterdams"),
    ROTTERDAMS("rotterdams"),
    HAAGS("haags");

    private final String value;

    GameVariant(final String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static GameVariant fromValue(final String value) {
        for (final GameVariant variant : values()) {
            if (variant.value.equalsIgnoreCase(value) || variant.name().equalsIgnoreCase(value)) {
                return variant;
            }
        }
        throw new IllegalArgumentException("Unknown GameVariant: " + value);
    }

    @Override
    public String toString() {
        return value;
    }
}
