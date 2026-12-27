package nl.appsource.cardserver.webflux;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.regex.Pattern;

@Slf4j
@RestController
public class OpenApiSchemaController {

    private static final Pattern SAFE_SCHEMA_NAME = Pattern.compile("^[a-zA-Z0-9._-]+$");

    private final OpenApiSchemaProvider schemaProvider = new OpenApiSchemaProvider();

    @GetMapping(value = "/schema/{schemaName}", produces = "application/yaml")
    public ResponseEntity<String> getSchema(@PathVariable final String schemaName) {
        if (schemaName == null || schemaName.contains("..") || !SAFE_SCHEMA_NAME.matcher(schemaName).matches()) {
            return ResponseEntity.badRequest().build();
        }
        log.info("Getting OpenAPI schema {}", schemaName);
        final String schema = schemaProvider.getSchema(schemaName);
        if (schema == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/yaml"))
            .body(schema);
    }
}
