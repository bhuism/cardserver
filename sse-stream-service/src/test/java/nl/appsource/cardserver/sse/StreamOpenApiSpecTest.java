package nl.appsource.cardserver.sse;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class StreamOpenApiSpecTest {

    @Test
    @SuppressWarnings("unchecked")
    void streamOpenApiSpecContainsSseEndpointAndSchemas() throws IOException {
        final Yaml yaml = new Yaml();
        final Map<String, Object> spec;
        try (InputStream is = getClass().getResourceAsStream("/static/schema/stream-api.yaml")) {
            assertThat(is).isNotNull();
            spec = yaml.load(is);
        }

        assertThat(spec.get("openapi")).isEqualTo("3.0.3");
        final Map<String, Map<String, Map<String, Object>>> paths =
            (Map<String, Map<String, Map<String, Object>>>) spec.get("paths");

        assertThat(paths.keySet()).containsExactly("/api/v1/stream/events");
        assertThat(paths.get("/api/v1/stream/events").get("get").get("operationId")).isEqualTo("streamEvents");

        final Path unifiedPath = Path.of("../openapi/api.yaml");
        if (Files.exists(unifiedPath)) {
            final Map<String, Object> unified = yaml.load(Files.readString(unifiedPath));
            assertThat(unified.get("openapi")).isEqualTo("3.0.3");
            final Map<String, Object> unifiedPaths = (Map<String, Object>) unified.get("paths");
            assertThat(unifiedPaths.keySet()).containsAll(Set.copyOf(paths.keySet()));
        }
    }
}
