package nl.appsource.cardserver.command;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CommandOpenApiSpecTest {

    @Test
    @SuppressWarnings("unchecked")
    void commandOpenApiSpecContainsAllCommandPathsAndOperations() throws IOException {
        final Yaml yaml = new Yaml();
        final Map<String, Object> spec;
        try (InputStream is = getClass().getResourceAsStream("/static/schema/command-api.yaml")) {
            assertThat(is).isNotNull();
            spec = yaml.load(is);
        }

        assertThat(spec.get("openapi")).isEqualTo("3.0.3");
        final Map<String, Map<String, Map<String, Object>>> paths =
            (Map<String, Map<String, Map<String, Object>>>) spec.get("paths");

        assertThat(paths.keySet()).containsExactlyInAnyOrder(
            "/api/v1/auth/load-user",
            "/api/v1/games",
            "/api/v1/games/{gameId}",
            "/api/v1/games/{gameId}/events",
            "/api/v1/booms",
            "/api/v1/booms/{boomId}/play",
            "/api/v1/users/me/preferences",
            "/api/v1/users/me/invites",
            "/api/v1/users/me/invites/{targetUserId}",
            "/api/v1/users/messages",
            "/api/v1/feedback"
        );

        assertThat(paths.get("/api/v1/auth/load-user").get("post").get("operationId")).isEqualTo("loadUser");
        assertThat(paths.get("/api/v1/games").get("post").get("operationId")).isEqualTo("createGame");
        assertThat(paths.get("/api/v1/games/{gameId}").get("delete").get("operationId")).isEqualTo("deleteGame");
        assertThat(paths.get("/api/v1/games/{gameId}/events").get("post").get("operationId")).isEqualTo("submitGameEvent");
        assertThat(paths.get("/api/v1/booms").get("post").get("operationId")).isEqualTo("createBoom");
        assertThat(paths.get("/api/v1/booms/{boomId}/play").get("post").get("operationId")).isEqualTo("playBoom");
        assertThat(paths.get("/api/v1/users/me/preferences").get("put").get("operationId")).isEqualTo("updatePreferences");
        assertThat(paths.get("/api/v1/users/me/invites").get("post").get("operationId")).isEqualTo("createInvite");
        assertThat(paths.get("/api/v1/users/me/invites/{targetUserId}").get("delete").get("operationId")).isEqualTo("deleteInvite");
        assertThat(paths.get("/api/v1/users/messages").get("post").get("operationId")).isEqualTo("sendMessage");
        assertThat(paths.get("/api/v1/feedback").get("post").get("operationId")).isEqualTo("createFeedback");

        final Path unifiedPath = Path.of("../openapi/api.yaml");
        if (Files.exists(unifiedPath)) {
            final Map<String, Object> unified = yaml.load(Files.readString(unifiedPath));
            assertThat(unified.get("openapi")).isEqualTo("3.0.3");
            final Map<String, Object> unifiedPaths = (Map<String, Object>) unified.get("paths");
            assertThat(unifiedPaths.keySet()).containsAll(Set.copyOf(paths.keySet()));
        }
    }
}
