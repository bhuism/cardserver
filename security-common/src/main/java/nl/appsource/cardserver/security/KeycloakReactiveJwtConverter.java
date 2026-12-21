package nl.appsource.cardserver.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import reactor.core.publisher.Mono;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class KeycloakReactiveJwtConverter implements Converter<Jwt, Mono<AbstractAuthenticationToken>> {

    private static final String CLAIM_REALM_ACCESS = "realm_access";
    private static final String CLAIM_RESOURCE_ACCESS = "resource_access";
    private static final String CLAIM_ROLES = "roles";
    private static final String ROLE_PREFIX = "ROLE_";

    private final String clientId;
    private final PlayerIdResolver playerIdResolver;

    public KeycloakReactiveJwtConverter(final String clientId, final JwtClaimExtractor claimExtractor) {
        this(clientId, jwt -> Mono.fromSupplier(() -> claimExtractor.extractPlayerId(jwt)));
    }

    public KeycloakReactiveJwtConverter(final String clientId, final PlayerIdResolver playerIdResolver) {
        this.clientId = clientId;
        this.playerIdResolver = playerIdResolver;
    }

    @Override
    public Mono<AbstractAuthenticationToken> convert(final Jwt jwt) {
        final Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        extractRealmRoles(jwt, authorities);
        extractResourceRoles(jwt, authorities);
        return playerIdResolver.resolvePlayerId(jwt)
            .map(principalName -> new JwtAuthenticationToken(jwt, authorities, principalName));
    }

    private void extractRealmRoles(final Jwt jwt, final Set<GrantedAuthority> authorities) {
        final Map<String, Object> realmAccess = jwt.getClaimAsMap(CLAIM_REALM_ACCESS);
        if (realmAccess == null) {
            return;
        }
        addRolesFromMap(realmAccess, authorities);
    }

    @SuppressWarnings("unchecked")
    private void extractResourceRoles(final Jwt jwt, final Set<GrantedAuthority> authorities) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        final Map<String, Object> resourceAccess = jwt.getClaimAsMap(CLAIM_RESOURCE_ACCESS);
        if (resourceAccess == null) {
            return;
        }
        final Object clientEntry = resourceAccess.get(clientId);
        if (clientEntry instanceof Map<?, ?> clientMap) {
            addRolesFromMap((Map<String, Object>) clientMap, authorities);
        }
    }

    private void addRolesFromMap(final Map<String, Object> container, final Set<GrantedAuthority> authorities) {
        final Object rolesObj = container.get(CLAIM_ROLES);
        if (rolesObj instanceof Collection<?> roles) {
            for (final Object roleObj : roles) {
                if (roleObj instanceof String role && !role.isBlank()) {
                    final String normalized = role.trim().toUpperCase(Locale.ROOT);
                    final String authority = normalized.startsWith(ROLE_PREFIX) ? normalized : ROLE_PREFIX + normalized;
                    authorities.add(new SimpleGrantedAuthority(authority));
                }
            }
        }
    }
}
