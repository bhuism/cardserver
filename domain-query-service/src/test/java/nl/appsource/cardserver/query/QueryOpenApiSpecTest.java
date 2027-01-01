package nl.appsource.cardserver.query;

import nl.appsource.cardserver.webflux.OpenApiSchemaProvider;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class QueryOpenApiSpecTest {

    @Test
    @SuppressWarnings("unchecked")
    void queryOpenApiSpecContainsAllQueryPathsAndOperations() {
        final Yaml yaml = new Yaml();
        final Map<String, Object> spec = yaml.load(new OpenApiSchemaProvider().getSchema("query-api.yaml"));

        assertThat(spec.get("openapi")).isEqualTo("3.0.3");
        final List<Map<String, Object>> servers = (List<Map<String, Object>>) spec.get("servers");
        assertThat(servers)
            .extracting(server -> server.get("url"))
            .containsExactly("https://api.klaversjassen.nl", "http://localhost:8082");
        final Map<String, Map<String, Map<String, Object>>> paths =
            (Map<String, Map<String, Map<String, Object>>>) spec.get("paths");

        assertThat(paths.keySet()).containsExactlyInAnyOrder(
            "/",
            "/index.html",
            "/api/v1/games",
            "/api/v1/games/{gameId}",
            "/api/v1/booms",
            "/api/v1/booms/{boomId}",
            "/api/v1/users/me",
            "/api/v1/users/user/{userId}",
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
        assertThat(paths.get("/api/v1/users/user/{userId}").get("get").get("operationId")).isEqualTo("getUser");
        assertThat(paths.get("/api/v1/users/me/friends").get("get").get("operationId")).isEqualTo("getFriends");
        assertThat(paths.get("/api/v1/users/me/invites").get("get").get("operationId")).isEqualTo("getInvites");
        assertThat(paths.get("/api/v1/resync").get("get").get("operationId")).isEqualTo("getResyncSnapshot");
        assertThat(paths.get("/version.json").get("get").get("operationId")).isEqualTo("version");

    }
}
