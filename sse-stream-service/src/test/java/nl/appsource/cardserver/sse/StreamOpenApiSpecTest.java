package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.events.SseEventType;
import nl.appsource.cardserver.webflux.OpenApiSchemaProvider;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.util.Arrays;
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
        final Map<String, Object> streamEventsOp = paths.get("/api/v1/stream/events").get("get");
        assertThat(streamEventsOp.get("operationId")).isEqualTo("streamEvents");
        assertThat(paths.get("/api/v1/stream/sessions").get("get").get("operationId")).isEqualTo("getSseSessions");

        final Map<String, Object> responses = (Map<String, Object>) streamEventsOp.get("responses");
        final Map<String, Object> okResponse = (Map<String, Object>) responses.get("200");
        final Map<String, Object> content = (Map<String, Object>) okResponse.get("content");
        final Map<String, Object> sseContent = (Map<String, Object>) content.get("text/event-stream");
        final Map<String, Object> sseSchema = (Map<String, Object>) sseContent.get("schema");
        final Map<String, Object> sseItems = (Map<String, Object>) sseSchema.get("items");
        assertThat(sseItems.get("$ref")).isEqualTo("#/components/schemas/SseEvent");

        final Map<String, Object> components = (Map<String, Object>) spec.get("components");
        final Map<String, Map<String, Object>> schemas = (Map<String, Map<String, Object>>) components.get("schemas");

        final Map<String, Object> sseEventSchema = schemas.get("SseEvent");
        assertThat((List<String>) sseEventSchema.get("required")).containsExactlyInAnyOrder("event", "data");
        final Map<String, Map<String, Object>> sseEventProps =
            (Map<String, Map<String, Object>>) sseEventSchema.get("properties");
        assertThat(sseEventProps.get("event").get("$ref")).isEqualTo("#/components/schemas/SseEventType");
        assertThat(sseEventProps.get("data").get("$ref")).isEqualTo("#/components/schemas/EventEnvelope");

        final List<String> specSseEventTypes = (List<String>) schemas.get("SseEventType").get("enum");
        assertThat(specSseEventTypes).containsExactlyElementsOf(
            Arrays.stream(SseEventType.values()).map(SseEventType::getValue).toList()
        );

        final List<String> specOperations = (List<String>) schemas.get("OperationType").get("enum");
        assertThat(specOperations).containsExactlyElementsOf(
            Arrays.stream(OperationType.values()).map(Enum::name).toList()
        );

        final List<String> specEntityTypes = (List<String>) schemas.get("EntityType").get("enum");
        assertThat(specEntityTypes).containsExactlyElementsOf(
            Arrays.stream(EntityType.values()).map(Enum::name).toList()
        );

        final Map<String, Map<String, Object>> envelopeProps =
            (Map<String, Map<String, Object>>) schemas.get("EventEnvelope").get("properties");
        assertThat(envelopeProps.get("operation").get("$ref")).isEqualTo("#/components/schemas/OperationType");
        assertThat(envelopeProps.get("entityType").get("$ref")).isEqualTo("#/components/schemas/EntityType");
    }
}
