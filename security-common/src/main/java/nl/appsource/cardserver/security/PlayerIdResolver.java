package nl.appsource.cardserver.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.jwt.Jwt;
import reactor.core.publisher.Mono;

@FunctionalInterface
public interface PlayerIdResolver {

    Mono<String> resolvePlayerId(Jwt jwt);

    default Mono<String> resolveCurrentPlayerId(final Jwt jwt) {
        return ReactiveSecurityContextHolder.getContext()
            .mapNotNull(SecurityContext::getAuthentication)
            .filter(Authentication::isAuthenticated)
            .mapNotNull(Authentication::getName)
            .filter(name -> !name.isBlank())
            .switchIfEmpty(Mono.defer(() -> resolvePlayerId(jwt)));
    }
}
