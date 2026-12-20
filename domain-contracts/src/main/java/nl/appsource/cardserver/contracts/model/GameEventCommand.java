package nl.appsource.cardserver.contracts.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record GameEventCommand(
    UUID uuid,
    @NotBlank String gameId,
    @NotBlank String userId,
    @NotNull GameEventType eventType,
    Card card,
    Boolean say,
    long executionTime
) {

    public GameEventCommand {
        if (uuid == null) {
            uuid = UUID.randomUUID();
        }
    }
}
