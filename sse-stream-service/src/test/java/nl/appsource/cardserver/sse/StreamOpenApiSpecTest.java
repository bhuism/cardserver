package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.webflux.OpenApiSchemaProvider;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class StreamOpenApiSpecTest {

    @Test
    @SuppressWarnings("unchecked")
    void streamOpenApiSpecContainsSseEndpointAndSchemas() {
        final Yaml yaml = new Yaml();
        final Map<String, Object> spec = yaml.load(new OpenApiSchemaProvider().getSchema("stream-api.yaml"));

        assertThat(spec.get("openapi")).isEqualTo("3.0.3");
        final List<Map<String, Object>> servers = (List<Map<String, Object>>) spec.get("servers");
        assertThat(servers)
            .extracting(server -> server.get("url"))
            .containsExactly("https://api.klaversjassen.nl", "http://localhost:8083");
        final Map<String, Map<String, Map<String, Object>>> paths =
            (Map<String, Map<String, Map<String, Object>>>) spec.get("paths");

        assertThat(paths.keySet()).containsExactlyInAnyOrder("/api/v1/stream/events", "/api/v1/stream/sessions");
        assertThat(paths.get("/api/v1/stream/events").get("get").get("operationId")).isEqualTo("streamEvents");
        assertThat(paths.get("/api/v1/stream/sessions").get("get").get("operationId")).isEqualTo("getSseSessions");

    }
}
