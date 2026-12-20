package nl.appsource.cardserver.query;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class QueryOpenApiSpecTest {

    @Test
    @SuppressWarnings("unchecked")
    void queryOpenApiSpecContainsAllQueryPathsAndOperations() throws IOException {
        final Yaml yaml = new Yaml();
        final Map<String, Object> spec;
        try (InputStream is = getClass().getResourceAsStream("/static/schema/query-api.yaml")) {
            assertThat(is).isNotNull();
            spec = yaml.load(is);
        }

        assertThat(spec.get("openapi")).isEqualTo("3.0.3");
        final Map<String, Map<String, Map<String, Object>>> paths =
            (Map<String, Map<String, Map<String, Object>>>) spec.get("paths");

        assertThat(paths.keySet()).containsExactlyInAnyOrder(
            "/api/v1/games",
            "/api/v1/games/{gameId}",
            "/api/v1/booms",
            "/api/v1/booms/{boomId}",
            "/api/v1/users/me",
            "/api/v1/users/{userId}",
            "/api/v1/users/me/friends",
            "/api/v1/users/me/invites",
            "/api/v1/resync",
            "/version.json"
        );

        assertThat(paths.get("/api/v1/games").get("get").get("operationId")).isEqualTo("getGames");
        assertThat(paths.get("/api/v1/games/{gameId}").get("get").get("operationId")).isEqualTo("getGame");
        assertThat(paths.get("/api/v1/booms").get("get").get("operationId")).isEqualTo("getBooms");
        assertThat(paths.get("/api/v1/booms/{boomId}").get("get").get("operationId")).isEqualTo("getBoom");
        assertThat(paths.get("/api/v1/users/me").get("get").get("operationId")).isEqualTo("getSelf");
        assertThat(paths.get("/api/v1/users/{userId}").get("get").get("operationId")).isEqualTo("getUser");
        assertThat(paths.get("/api/v1/users/me/friends").get("get").get("operationId")).isEqualTo("getFriends");
        assertThat(paths.get("/api/v1/users/me/invites").get("get").get("operationId")).isEqualTo("getInvites");
        assertThat(paths.get("/api/v1/resync").get("get").get("operationId")).isEqualTo("getResyncSnapshot");
        assertThat(paths.get("/version.json").get("get").get("operationId")).isEqualTo("version");

        final Path unifiedPath = Path.of("../openapi/api.yaml");
        if (Files.exists(unifiedPath)) {
            final Map<String, Object> unified = yaml.load(Files.readString(unifiedPath));
            assertThat(unified.get("openapi")).isEqualTo("3.0.3");
            final Map<String, Object> unifiedPaths = (Map<String, Object>) unified.get("paths");
            assertThat(unifiedPaths.keySet()).containsAll(Set.copyOf(paths.keySet()));
        }
    }
}
