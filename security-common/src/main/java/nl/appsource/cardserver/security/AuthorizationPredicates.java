package nl.appsource.cardserver.security;

import org.springframework.security.core.Authentication;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

public final class AuthorizationPredicates {

    private AuthorizationPredicates() {
    }

    public static boolean isPlayerInGame(final String playerId, final List<String> players, final String creator) {
        if (playerId == null || playerId.isBlank()) {
            return false;
        }
        if (playerId.equals(creator)) {
            return true;
        }
        return players != null && players.contains(playerId);
    }

    public static boolean isCreator(final String playerId, final String creator) {
        return playerId != null && !playerId.isBlank() && playerId.equals(creator);
    }

    public static boolean isSelf(final String playerId, final String targetUserId) {
        return playerId != null && !playerId.isBlank() && playerId.equals(targetUserId);
    }

    public static boolean isRecipient(final String playerId, final Collection<String> recipients) {
        return playerId != null && !playerId.isBlank() && recipients != null && recipients.contains(playerId);
    }

    public static boolean hasRole(final Authentication authentication, final String role) {
        if (authentication == null || role == null || role.isBlank()) {
            return false;
        }
        final String normalized = role.trim().toUpperCase(Locale.ROOT);
        final String expected = normalized.startsWith("ROLE_") ? normalized : "ROLE_" + normalized;
        return authentication.getAuthorities().stream()
            .anyMatch(authority -> expected.equals(authority.getAuthority()));
    }
}
