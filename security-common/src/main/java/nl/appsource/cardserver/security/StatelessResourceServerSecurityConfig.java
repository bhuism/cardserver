package nl.appsource.cardserver.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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
        final KeycloakReactiveJwtConverter jwtConverter,
        final Environment environment
    ) {
        final String[] publicPaths = properties.getPublicPaths().toArray(String[]::new);
        final ServerWebExchangeMatcher managementActuatorMatcher = managementActuatorMatcher(environment);
        return http
            .csrf(ServerHttpSecurity.CsrfSpec::disable)
            .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
            .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
            .requestCache(ServerHttpSecurity.RequestCacheSpec::disable)
            .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
            .cors(cors -> cors.configurationSource(corsConfigurationSource(properties)))
            .exceptionHandling(exceptions -> exceptions
                .authenticationEntryPoint((exchange, ex) -> writeProblemDetail(
                    exchange,
                    HttpStatus.UNAUTHORIZED,
                    "Unauthorized",
                    "Authentication is required to access this resource"
                ))
                .accessDeniedHandler((exchange, ex) -> writeProblemDetail(
                    exchange,
                    HttpStatus.FORBIDDEN,
                    "Forbidden",
                    "Access denied"
                ))
            )
            .authorizeExchange(exchanges -> {
                exchanges.matchers(managementActuatorMatcher).permitAll();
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

    private static ServerWebExchangeMatcher managementActuatorMatcher(final Environment environment) {
        return exchange -> {
            final InetSocketAddress localAddress = exchange.getRequest().getLocalAddress();
            final Integer managementPort = environment.getProperty("local.management.port", Integer.class);
            final Integer serverPort = environment.getProperty("local.server.port", Integer.class);
            final HttpMethod method = exchange.getRequest().getMethod();
            final String path = exchange.getRequest().getPath().value();
            final boolean isReadMethod = HttpMethod.GET.equals(method) || HttpMethod.HEAD.equals(method);
            final boolean isActuatorPath = "/actuator".equals(path) || path.startsWith("/actuator/");
            if (localAddress != null
                && managementPort != null
                && localAddress.getPort() == managementPort
                && !managementPort.equals(serverPort)
                && isReadMethod
                && isActuatorPath) {
                return ServerWebExchangeMatcher.MatchResult.match();
            }
            return ServerWebExchangeMatcher.MatchResult.notMatch();
        };
    }

    private static Mono<Void> writeProblemDetail(
        final ServerWebExchange exchange,
        final HttpStatus status,
        final String title,
        final String detail
    ) {
        final ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.empty();
        }
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        final String instance = escapeJson(exchange.getRequest().getPath().value());
        final String body = "{\"type\":\"about:blank\",\"title\":\"" + escapeJson(title)
            + "\",\"status\":" + status.value()
            + ",\"detail\":\"" + escapeJson(detail)
            + "\",\"instance\":\"" + instance + "\"}";
        final DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    private static String escapeJson(final String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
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
