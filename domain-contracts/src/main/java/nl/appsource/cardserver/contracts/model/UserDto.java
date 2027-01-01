package nl.appsource.cardserver.contracts.model;

import java.time.Instant;
import java.util.Set;

public record UserDto(
    String id,
    long version,
    String displayName,
    String name,
    String email,
    String photoURL,
    String providerId,
    String subject,
    boolean skipAnimation,
    GameVariant gameVariant,
    ScreenOrientation screenOrientation,
    Theme theme,
    AiRisc aiRisc,
    boolean autoKnock,
    Set<String> invites,
    Instant lastLogin,
    Instant created,
    Instant updated
) implements UserProfileDto {

    public UserDto {
        invites = invites == null ? Set.of() : Set.copyOf(invites);
    }

    public PublicUserDto toPublicUser() {
        return new PublicUserDto(id, version, displayName, name, photoURL);
    }
}
