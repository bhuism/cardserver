package nl.appsource.cardserver.documents.mapper;

import nl.appsource.cardserver.contracts.model.PublicUserDto;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.documents.entity.User;

import java.util.ArrayList;
import java.util.Set;

public final class UserDocumentMapper {

    private UserDocumentMapper() {
    }

    public static UserDto toDto(final User user) {
        return new UserDto(
            user.getId(),
            user.getVersion(),
            user.getDisplayName(),
            user.getName(),
            user.getEmail(),
            user.getPhotoURL(),
            user.getProviderId(),
            user.getSubject(),
            Boolean.TRUE.equals(user.getSkipAnimation()),
            user.getGameVariant(),
            user.getScreenOrientation(),
            user.getTheme(),
            user.getAiRisc(),
            Boolean.TRUE.equals(user.getAutoKnock()),
            user.getInvites() == null ? Set.of() : Set.copyOf(user.getInvites()),
            user.getLastLogin(),
            user.getCreated(),
            user.getUpdated()
        );
    }

    public static PublicUserDto toPublicDto(final User user) {
        return new PublicUserDto(
            user.getId(),
            user.getVersion(),
            user.getDisplayName(),
            user.getName(),
            user.getPhotoURL()
        );
    }

    public static User toDocument(final UserDto dto) {
        final User user = new User();
        user.setId(dto.id());
        user.setVersion(dto.version());
        user.setDisplayName(dto.displayName());
        user.setName(dto.name());
        user.setEmail(dto.email());
        user.setPhotoURL(dto.photoURL());
        user.setProviderId(dto.providerId());
        user.setSubject(dto.subject());
        user.setSkipAnimation(dto.skipAnimation());
        user.setGameVariant(dto.gameVariant());
        user.setScreenOrientation(dto.screenOrientation());
        user.setTheme(dto.theme());
        user.setAiRisc(dto.aiRisc());
        user.setAutoKnock(dto.autoKnock());
        user.setInvites(new ArrayList<>(dto.invites()));
        user.setLastLogin(dto.lastLogin());
        user.setCreated(dto.created());
        user.setUpdated(dto.updated());
        return user;
    }
}
