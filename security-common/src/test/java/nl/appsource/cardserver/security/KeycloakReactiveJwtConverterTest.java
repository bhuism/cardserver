package nl.appsource.cardserver.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeycloakReactiveJwtConverterTest {

    @Test
    void extractsRealmAndResourceRolesAndPlayerIdStatelessly() {
        final JwtClaimExtractor extractor = new JwtClaimExtractor("tenant_id");
        final KeycloakReactiveJwtConverter converter = new KeycloakReactiveJwtConverter("cardserver", extractor);

        final Instant now = Instant.now();
        final Jwt jwt = Jwt.withTokenValue("token-value")
            .header("alg", "RS256")
            .subject("sub-123")
            .claim("tenant_id", "player-42")
            .claim("email", "player42@example.com")
            .claim("name", "Player 42")
            .claim("realm_access", Map.of("roles", List.of("user", "ROLE_PLAYER")))
            .claim("resource_access", Map.of("cardserver", Map.of("roles", List.of("admin"))))
            .issuedAt(now)
            .expiresAt(now.plusSeconds(300))
            .build();

        StepVerifier.create(converter.convert(jwt))
            .assertNext((final AbstractAuthenticationToken token) -> {
                assertEquals("player-42", token.getName());
                final Set<String> authorities = token.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority)
                    .collect(Collectors.toSet());
                assertEquals(Set.of("ROLE_USER", "ROLE_PLAYER", "ROLE_ADMIN"), authorities);
                assertTrue(AuthorizationPredicates.hasRole(token, "admin"));
                assertFalse(AuthorizationPredicates.hasRole(token, "moderator"));
            })
            .verifyComplete();

        assertEquals("player42@example.com", extractor.extractEmail(jwt).orElseThrow());
        assertEquals("Player 42", extractor.extractName(jwt).orElseThrow());
        assertTrue(extractor.extractExpiration(jwt).isPresent());
    }

    @Test
    void fallsBackToSubjectWhenConfiguredClaimMissing() {
        final JwtClaimExtractor extractor = new JwtClaimExtractor("tenant_id");
        final KeycloakReactiveJwtConverter converter = new KeycloakReactiveJwtConverter("cardserver", extractor);

        final Jwt jwt = Jwt.withTokenValue("token-value")
            .header("alg", "RS256")
            .subject("sub-fallback")
            .build();

        StepVerifier.create(converter.convert(jwt))
            .assertNext(token -> {
                assertEquals("sub-fallback", token.getName());
                assertTrue(token.getAuthorities().isEmpty());
            })
            .verifyComplete();
    }

    @Test
    void authorizationPredicatesWorkAsExpected() {
        assertTrue(AuthorizationPredicates.isPlayerInGame("p1", List.of("p1", "p2", "p3", "p4"), "creator"));
        assertTrue(AuthorizationPredicates.isPlayerInGame("creator", List.of("p1", "p2", "p3", "p4"), "creator"));
        assertFalse(AuthorizationPredicates.isPlayerInGame("intruder", List.of("p1", "p2", "p3", "p4"), "creator"));
        assertTrue(AuthorizationPredicates.isCreator("creator", "creator"));
        assertFalse(AuthorizationPredicates.isCreator("p1", "creator"));
        assertTrue(AuthorizationPredicates.isSelf("p1", "p1"));
        assertFalse(AuthorizationPredicates.isSelf("p1", "p2"));
        assertTrue(AuthorizationPredicates.isRecipient("p2", Set.of("p2", "p3")));
        assertFalse(AuthorizationPredicates.isRecipient("p1", Set.of("p2", "p3")));
    }

    @Test
    void usesCustomPlayerIdResolverForPrincipalName() {
        final PlayerIdResolver resolver = jwt -> Mono.just("couchbase-user-id-1");
        final KeycloakReactiveJwtConverter converter = new KeycloakReactiveJwtConverter("cardserver", resolver);

        final Jwt jwt = Jwt.withTokenValue("token-value")
            .header("alg", "RS256")
            .subject("keycloak-sub-123")
            .build();

        StepVerifier.create(converter.convert(jwt))
            .assertNext(token -> assertEquals("couchbase-user-id-1", token.getName()))
            .verifyComplete();
    }

    @Test
    void resolveCurrentPlayerIdPrefersSecurityContextAndFallsBackToResolver() {
        final AtomicInteger calls = new AtomicInteger();
        final PlayerIdResolver resolver = jwt -> Mono.fromSupplier(() -> {
            calls.incrementAndGet();
            return "resolved-from-fallback";
        });

        final Jwt jwt = Jwt.withTokenValue("token-value")
            .header("alg", "RS256")
            .subject("keycloak-sub-123")
            .build();

        final JwtAuthenticationToken auth = new JwtAuthenticationToken(jwt, List.of(), "couchbase-user-id-1");

        StepVerifier.create(resolver.resolveCurrentPlayerId(jwt)
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(auth)))
            .expectNext("couchbase-user-id-1")
            .verifyComplete();
        assertEquals(0, calls.get());

        StepVerifier.create(resolver.resolveCurrentPlayerId(jwt))
            .expectNext("resolved-from-fallback")
            .verifyComplete();
        assertEquals(1, calls.get());
    }

    @Test
    void defaultPublicPathsExcludeActuatorEndpoints() {
        final CardserverSecurityProperties properties = new CardserverSecurityProperties();
        assertFalse(properties.getPublicPaths().contains("/actuator/**"));
        assertTrue(properties.getPublicPaths().contains("/version.json"));
        assertTrue(properties.getPublicPaths().contains("/schema/**"));
    }
}
