package nl.appsource.cardserver.contracts.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record UpdatePreferencesRequest(
    @NotBlank String displayName,
    boolean skipAnimation,
    @NotNull GameVariant gameVariant,
    @NotNull ScreenOrientation screenOrientation,
    @NotNull Theme theme,
    @NotNull AiRisc aiRisc,
    boolean autoKnock
) {
}
