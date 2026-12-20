package nl.appsource.cardserver.webflux;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "cardserver.webflux")
public class CardserverWebFluxProperties {

    private List<String> allowedOrigins = List.of(
        "https://www.klaversjassen.nl",
        "https://klaversjassen.nl",
        "http://localhost:4280",
        "http://localhost:3000"
    );

    public List<String> getAllowedOrigins() {
        return List.copyOf(allowedOrigins);
    }

    public void setAllowedOrigins(final List<String> value) {
        this.allowedOrigins = value == null ? List.of() : List.copyOf(value);
    }
}
