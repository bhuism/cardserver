package nl.appsource.cardserver.webflux;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class OpenApiSchemaProvider {

    private static final String SPEC_RESOURCE = "static/schema/api.yaml";
    private static final Set<String> HTTP_METHODS = Set.of("get", "post", "put", "delete", "patch", "options", "head", "trace");
    private static final Map<String, ServiceSpec> SERVICES = Map.of(
        "command-api.yaml", new ServiceSpec(
            "domain-command-service",
            "Cardserver Domain Command Service API",
            "Write/command endpoints for the Klaverjas Cardserver (`domain-command-service`). "
                + "All endpoints require a Keycloak OIDC/OAuth2 Bearer JWT.",
            8081
        ),
        "query-api.yaml", new ServiceSpec(
            "domain-query-service",
            "Cardserver Domain Query Service API",
            "Read/query and resync snapshot endpoints for the Klaverjas Cardserver (`domain-query-service`). "
                + "All `/api/v1/**` endpoints require a Keycloak OIDC/OAuth2 Bearer JWT.",
            8082
        ),
        "stream-api.yaml", new ServiceSpec(
            "sse-stream-service",
            "Cardserver SSE Stream Service API",
            "Stateless real-time Server-Sent Events endpoint for the Klaverjas Cardserver (`sse-stream-service`). "
                + "Requires a Keycloak OIDC/OAuth2 Bearer JWT.",
            8083
        )
    );

    private final Map<String, String> schemas;

    public OpenApiSchemaProvider() {
        this.schemas = generateSchemas(loadSpec());
    }

    public String getSchema(final String schemaName) {
        return schemas.get(schemaName);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> loadSpec() {
        try (InputStream input = OpenApiSchemaProvider.class.getClassLoader().getResourceAsStream(SPEC_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException("OpenAPI specification resource not found: " + SPEC_RESOURCE);
            }
            return (Map<String, Object>) new Yaml(new SafeConstructor(new LoaderOptions())).load(input);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read OpenAPI specification resource: " + SPEC_RESOURCE, ex);
        }
    }

    private Map<String, String> generateSchemas(final Map<String, Object> source) {
        final Map<String, String> generated = new LinkedHashMap<>();
        for (final Map.Entry<String, ServiceSpec> serviceEntry : SERVICES.entrySet()) {
            generated.put(serviceEntry.getKey(), renderSchema(source, serviceEntry.getValue()));
        }
        return Map.copyOf(generated);
    }

    private String renderSchema(final Map<String, Object> source, final ServiceSpec service) {
        final Map<String, Object> document = new LinkedHashMap<>(source);
        document.put("info", serviceInfo(source, service));
        document.put("servers", serviceServers(source, service));

        final Set<String> usedTags = new LinkedHashSet<>();
        document.put("paths", servicePaths(source, service, usedTags));
        document.put("tags", serviceTags(source, usedTags));

        final DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setPrettyFlow(true);
        options.setIndent(2);
        options.setLineBreak(DumperOptions.LineBreak.UNIX);
        return new Yaml(options).dump(document);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> serviceInfo(final Map<String, Object> source, final ServiceSpec service) {
        final Map<String, Object> info = new LinkedHashMap<>((Map<String, Object>) source.get("info"));
        info.put("title", service.title());
        info.put("description", service.description());
        return info;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> serviceServers(final Map<String, Object> source, final ServiceSpec service) {
        final String localUrl = "http://localhost:" + service.port();
        return ((List<Map<String, Object>>) source.get("servers")).stream()
            .filter(server -> {
                final Object url = server.get("url");
                return url instanceof String serverUrl
                    && (!serverUrl.startsWith("http://localhost:") || localUrl.equals(serverUrl));
            })
            .toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> servicePaths(
        final Map<String, Object> source,
        final ServiceSpec service,
        final Set<String> usedTags
    ) {
        final Map<String, Object> paths = (Map<String, Object>) source.get("paths");
        final Map<String, Object> servicePaths = new LinkedHashMap<>();
        for (final Map.Entry<String, Object> pathEntry : paths.entrySet()) {
            final Map<String, Object> pathItem = (Map<String, Object>) pathEntry.getValue();
            final Map<String, Object> servicePathItem = new LinkedHashMap<>();
            boolean containsServiceOperation = false;
            for (final Map.Entry<String, Object> itemEntry : pathItem.entrySet()) {
                if (!HTTP_METHODS.contains(itemEntry.getKey())) {
                    servicePathItem.put(itemEntry.getKey(), itemEntry.getValue());
                    continue;
                }

                final Map<String, Object> operation = (Map<String, Object>) itemEntry.getValue();
                final Object description = operation.get("description");
                if (description instanceof String text && text.contains("Served by `" + service.serviceName() + "`")) {
                    servicePathItem.put(itemEntry.getKey(), operation);
                    containsServiceOperation = true;
                    final Object operationTags = operation.get("tags");
                    if (operationTags instanceof List<?> tags) {
                        tags.stream().filter(String.class::isInstance).map(String.class::cast).forEach(usedTags::add);
                    }
                }
            }
            if (containsServiceOperation) {
                servicePaths.put(pathEntry.getKey(), servicePathItem);
            }
        }
        return servicePaths;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> serviceTags(final Map<String, Object> source, final Set<String> usedTags) {
        final List<Map<String, Object>> tags = (List<Map<String, Object>>) source.get("tags");
        final List<Map<String, Object>> serviceTags = new ArrayList<>();
        for (final Map<String, Object> tag : tags) {
            if (usedTags.contains(tag.get("name"))) {
                serviceTags.add(tag);
            }
        }
        return serviceTags;
    }

    private record ServiceSpec(String serviceName, String title, String description, int port) {
    }
}
