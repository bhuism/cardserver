package nl.appsource.cardserver.contracts.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum Theme {

    AUTO("auto"),
    LIGHT("light"),
    DARK("dark");

    private final String value;

    Theme(final String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static Theme fromValue(final String value) {
        for (final Theme theme : values()) {
            if (theme.value.equalsIgnoreCase(value) || theme.name().equalsIgnoreCase(value)) {
                return theme;
            }
        }
        throw new IllegalArgumentException("Unknown Theme: " + value);
    }

    @Override
    public String toString() {
        return value;
    }
}
