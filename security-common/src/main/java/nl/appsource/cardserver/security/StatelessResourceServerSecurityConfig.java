package nl.appsource.cardserver.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import reactor.core.publisher.Mono;

import java.util.List;

@Configuration
@EnableWebFluxSecurity
@EnableConfigurationProperties(CardserverSecurityProperties.class)
public class StatelessResourceServerSecurityConfig {

    @Bean
    @ConditionalOnMissingBean
    public JwtClaimExtractor jwtClaimExtractor(final CardserverSecurityProperties properties) {
        return new JwtClaimExtractor(properties.getPlayerIdClaim());
    }

    @Bean
    @ConditionalOnMissingBean
    public PlayerIdResolver playerIdResolver(final JwtClaimExtractor jwtClaimExtractor) {
        return jwt -> Mono.fromSupplier(() -> jwtClaimExtractor.extractPlayerId(jwt));
    }

    @Bean
    @ConditionalOnMissingBean
    public KeycloakReactiveJwtConverter keycloakReactiveJwtConverter(
        final CardserverSecurityProperties properties,
        final PlayerIdResolver playerIdResolver
    ) {
        return new KeycloakReactiveJwtConverter(properties.getClientId(), playerIdResolver);
    }

    @Bean
    @ConditionalOnMissingBean(SecurityWebFilterChain.class)
    public SecurityWebFilterChain statelessSecurityWebFilterChain(
        final ServerHttpSecurity http,
        final CardserverSecurityProperties properties,
        final KeycloakReactiveJwtConverter jwtConverter
    ) {
        final String[] publicPaths = properties.getPublicPaths().toArray(String[]::new);
        return http
            .csrf(ServerHttpSecurity.CsrfSpec::disable)
            .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
            .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
            .requestCache(ServerHttpSecurity.RequestCacheSpec::disable)
            .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
            .cors(cors -> cors.configurationSource(corsConfigurationSource(properties)))
            .authorizeExchange(exchanges -> {
                if (publicPaths.length > 0) {
                    exchanges.pathMatchers(HttpMethod.GET, publicPaths).permitAll();
                }
                exchanges.pathMatchers(HttpMethod.OPTIONS, "/**").permitAll();
                exchanges.pathMatchers("/api/v1/**").authenticated();
                exchanges.anyExchange().denyAll();
            })
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtConverter)))
            .build();
    }

    private CorsConfigurationSource corsConfigurationSource(final CardserverSecurityProperties properties) {
        final CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        config.setAllowedOrigins(properties.getAllowedOrigins());
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("CardServerVersion", "X-SSE-Session-Id"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        final UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
