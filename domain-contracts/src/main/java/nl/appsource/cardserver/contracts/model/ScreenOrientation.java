package nl.appsource.cardserver.contracts.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum ScreenOrientation {

    AUTO("auto"),
    PORTRAIT("portrait"),
    LANDSCAPE("landscape");

    private final String value;

    ScreenOrientation(final String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static ScreenOrientation fromValue(final String value) {
        for (final ScreenOrientation orientation : values()) {
            if (orientation.value.equalsIgnoreCase(value) || orientation.name().equalsIgnoreCase(value)) {
                return orientation;
            }
        }
        throw new IllegalArgumentException("Unknown ScreenOrientation: " + value);
    }

    @Override
    public String toString() {
        return value;
    }
}
