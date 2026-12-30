package nl.appsource.cardserver.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.Optional;

public class JwtClaimExtractor {

    private final String playerIdClaim;

    public JwtClaimExtractor(final String playerIdClaim) {
        this.playerIdClaim = (playerIdClaim == null || playerIdClaim.isBlank()) ? "sub" : playerIdClaim;
    }

    public Optional<String> extractCanonicalPlayerId(final Jwt jwt) {
        if (!"sub".equals(playerIdClaim)) {
            final String configured = jwt.getClaimAsString(playerIdClaim);
            if (configured != null && !configured.isBlank()) {
                return Optional.of(configured);
            }
        }
        return Optional.ofNullable(jwt.getClaimAsString("player_id"))
            .filter(value -> !value.isBlank());
    }

    public String extractPlayerId(final Jwt jwt) {
        final String claimValue = jwt.getClaimAsString(playerIdClaim);
        if (claimValue != null && !claimValue.isBlank()) {
            return claimValue;
        }
        final String canonical = jwt.getClaimAsString("player_id");
        if (canonical != null && !canonical.isBlank()) {
            return canonical;
        }
        final String subject = jwt.getSubject();
        if (subject != null && !subject.isBlank()) {
            return subject;
        }
        throw new IllegalArgumentException("JWT does not contain a valid player ID claim or subject");
    }

    public Optional<String> extractTenantId(final Jwt jwt) {
        return Optional.ofNullable(jwt.getClaimAsString("tenant_id"))
            .filter(value -> !value.isBlank());
    }

    public Optional<String> extractEmail(final Jwt jwt) {
        return Optional.ofNullable(jwt.getClaimAsString("email"))
            .filter(value -> !value.isBlank());
    }

    public Optional<String> extractName(final Jwt jwt) {
        final String name = jwt.getClaimAsString("name");
        if (name != null && !name.isBlank()) {
            return Optional.of(name);
        }
        final String preferred = jwt.getClaimAsString("preferred_username");
        return Optional.ofNullable(preferred).filter(value -> !value.isBlank());
    }

    public Optional<String> extractPhotoUrl(final Jwt jwt) {
        return Optional.ofNullable(jwt.getClaimAsString("picture"))
            .filter(value -> !value.isBlank());
    }

    public Optional<Instant> extractExpiration(final Jwt jwt) {
        return Optional.ofNullable(jwt.getExpiresAt());
    }
}
