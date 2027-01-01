package nl.appsource.cardserver.command;

import nl.appsource.cardserver.webflux.OpenApiSchemaProvider;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CommandOpenApiSpecTest {

    @Test
    @SuppressWarnings("unchecked")
    void commandOpenApiSpecContainsAllCommandPathsAndOperations() {
        final Yaml yaml = new Yaml();
        final Map<String, Object> spec = yaml.load(new OpenApiSchemaProvider().getSchema("command-api.yaml"));

        assertThat(spec.get("openapi")).isEqualTo("3.0.3");
        final List<Map<String, Object>> servers = (List<Map<String, Object>>) spec.get("servers");
        assertThat(servers)
            .extracting(server -> server.get("url"))
            .containsExactly("https://api.klaversjassen.nl", "http://localhost:8081");
        final Map<String, Map<String, Map<String, Object>>> paths =
            (Map<String, Map<String, Map<String, Object>>>) spec.get("paths");

        assertThat(paths.keySet()).containsExactlyInAnyOrder(
            "/api/v1/auth/load-user",
            "/api/v1/games",
            "/api/v1/games/{gameId}",
            "/api/v1/games/{gameId}/events",
            "/api/v1/booms",
            "/api/v1/booms/{boomId}/play",
            "/api/v1/users/{userId}/preferences",
            "/api/v1/users/{userId}/invites",
            "/api/v1/users/{userId}/invites/{targetUserId}",
            "/api/v1/users/messages",
            "/api/v1/feedback"
        );

        assertThat(paths.get("/api/v1/auth/load-user").get("post").get("operationId")).isEqualTo("loadUser");
        assertThat(paths.get("/api/v1/games").get("post").get("operationId")).isEqualTo("createGame");
        assertThat(paths.get("/api/v1/games/{gameId}").get("delete").get("operationId")).isEqualTo("deleteGame");
        assertThat(paths.get("/api/v1/games/{gameId}/events").get("post").get("operationId")).isEqualTo("submitGameEvent");
        assertThat(paths.get("/api/v1/booms").get("post").get("operationId")).isEqualTo("createBoom");
        assertThat(paths.get("/api/v1/booms/{boomId}/play").get("post").get("operationId")).isEqualTo("playBoom");
        assertThat(paths.get("/api/v1/users/{userId}/preferences").get("put").get("operationId")).isEqualTo("updatePreferences");
        assertThat(paths.get("/api/v1/users/{userId}/invites").get("post").get("operationId")).isEqualTo("createInvite");
        assertThat(paths.get("/api/v1/users/{userId}/invites/{targetUserId}").get("delete").get("operationId")).isEqualTo("deleteInvite");
        assertThat(paths.get("/api/v1/users/messages").get("post").get("operationId")).isEqualTo("sendMessage");
        assertThat(paths.get("/api/v1/feedback").get("post").get("operationId")).isEqualTo("createFeedback");

    }
}
