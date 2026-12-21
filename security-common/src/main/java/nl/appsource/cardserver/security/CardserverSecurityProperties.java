package nl.appsource.cardserver.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "cardserver.security")
public class CardserverSecurityProperties {

    private String clientId = "cardserver";
    private String playerIdClaim = "sub";
    private List<String> allowedOrigins = List.of(
        "https://www.klaversjassen.nl",
        "https://klaversjassen.nl",
        "http://localhost:4280",
        "http://localhost:3000"
    );
    private List<String> publicPaths = List.of(
        "/",
        "/index.html",
        "/favicon.ico",
        "/logo192.png",
        "/actuator/**",
        "/version.json",
        "/schema/**"
    );

    public String getClientId() {
        return clientId;
    }

    public void setClientId(final String value) {
        this.clientId = value;
    }

    public String getPlayerIdClaim() {
        return playerIdClaim;
    }

    public void setPlayerIdClaim(final String value) {
        this.playerIdClaim = value;
    }

    public List<String> getAllowedOrigins() {
        return List.copyOf(allowedOrigins);
    }

    public void setAllowedOrigins(final List<String> value) {
        this.allowedOrigins = value == null ? List.of() : List.copyOf(value);
    }

    public List<String> getPublicPaths() {
        return List.copyOf(publicPaths);
    }

    public void setPublicPaths(final List<String> value) {
        this.publicPaths = value == null ? List.of() : List.copyOf(value);
    }
}
