package nl.appsource.cardserver.webflux;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "cardserver.webflux")
public class CardserverWebFluxProperties {

    public static final String DEFAULT_GIT_HASH_HEADER_NAME = "CardServerVersion";

    private List<String> allowedOrigins = List.of(
        "https://www.klaversjassen.nl",
        "https://klaversjassen.nl",
        "http://localhost:4280",
        "http://localhost:3000"
    );

    private String gitHashHeaderName = DEFAULT_GIT_HASH_HEADER_NAME;

    public List<String> getAllowedOrigins() {
        return List.copyOf(allowedOrigins);
    }

    public void setAllowedOrigins(final List<String> value) {
        this.allowedOrigins = value == null ? List.of() : List.copyOf(value);
    }

    public String getGitHashHeaderName() {
        return gitHashHeaderName;
    }

    public void setGitHashHeaderName(final String value) {
        this.gitHashHeaderName = (value == null || value.isBlank()) ? DEFAULT_GIT_HASH_HEADER_NAME : value;
    }
}
