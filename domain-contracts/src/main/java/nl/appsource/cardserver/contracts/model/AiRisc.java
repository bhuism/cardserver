package nl.appsource.cardserver.contracts.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum AiRisc {

    VERYLOW("verylow"),
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high"),
    VERYHIGH("veryhigh");

    private final String value;

    AiRisc(final String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AiRisc fromValue(final String value) {
        for (final AiRisc risc : values()) {
            if (risc.value.equalsIgnoreCase(value) || risc.name().equalsIgnoreCase(value)) {
                return risc;
            }
        }
        throw new IllegalArgumentException("Unknown AiRisc: " + value);
    }

    @Override
    public String toString() {
        return value;
    }
}
