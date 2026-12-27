package nl.appsource.cardserver.webflux;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.http.codec.CodecCustomizer;
import org.springframework.boot.info.GitProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.http.codec.json.JacksonJsonDecoder;
import org.springframework.http.codec.json.JacksonJsonEncoder;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Properties;

@Slf4j
@Configuration
@EnableConfigurationProperties(CardserverWebFluxProperties.class)
@Import(OpenApiSchemaController.class)
@ImportRuntimeHints(WebFluxCommonRuntimeHints.class)
public class WebFluxCommonConfig {

    @Bean
    @ConditionalOnMissingBean
    public ProblemDetailErrorWebExceptionHandler problemDetailErrorWebExceptionHandler(final JsonMapper jsonMapper) {
        return new ProblemDetailErrorWebExceptionHandler(jsonMapper);
    }

    @Bean
    public CodecCustomizer cardserverJacksonCodecCustomizer(final JsonMapper jsonMapper) {
        return configurer -> {
            configurer.defaultCodecs().jacksonJsonEncoder(new JacksonJsonEncoder(jsonMapper));
            configurer.defaultCodecs().jacksonJsonDecoder(new JacksonJsonDecoder(jsonMapper));
        };
    }

    @Bean
    @ConditionalOnMissingBean(GitHashResponseHeaderWebFilter.class)
    public GitHashResponseHeaderWebFilter gitHashResponseHeaderWebFilter(
        final ObjectProvider<GitProperties> gitPropertiesProvider,
        final CardserverWebFluxProperties properties
    ) {
        final String gitHash = resolveGitHash(gitPropertiesProvider.getIfAvailable());
        return new GitHashResponseHeaderWebFilter(properties.getGitHashHeaderName(), gitHash);
    }

    @Bean
    @ConditionalOnMissingBean(CorsWebFilter.class)
    public CorsWebFilter corsWebFilter(final CardserverWebFluxProperties properties) {
        final CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        config.setAllowedOrigins(properties.getAllowedOrigins());
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of(properties.getGitHashHeaderName()));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        final UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsWebFilter(source);
    }

    private String resolveGitHash(final GitProperties gitProperties) {
        if (gitProperties != null && gitProperties.getCommitId() != null && !gitProperties.getCommitId().isBlank()) {
            return gitProperties.getCommitId();
        }
        final ClassPathResource resource = new ClassPathResource("git.properties");
        if (!resource.exists()) {
            return null;
        }
        try {
            final Properties props = PropertiesLoaderUtils.loadProperties(resource);
            final String commitId = firstNonBlank(
                props.getProperty("git.commit.id"),
                props.getProperty("git.commit.id.full"),
                props.getProperty("git.commit.id.abbrev")
            );
            return commitId;
        } catch (IOException ex) {
            log.warn("Failed to read git.properties from classpath", ex);
            return null;
        }
    }

    private String firstNonBlank(final String... values) {
        for (final String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
