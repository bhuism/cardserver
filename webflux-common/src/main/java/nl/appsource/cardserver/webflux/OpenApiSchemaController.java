package nl.appsource.cardserver.webflux;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
public class OpenApiSchemaController {

    private final OpenApiSchemaProvider schemaProvider = new OpenApiSchemaProvider();

    @GetMapping(value = "/schema/{schemaName}", produces = "application/yaml")
    public ResponseEntity<String> getSchema(@PathVariable final String schemaName) {
        log.debug("Getting OpenAPI schema {}", schemaName);
        final String schema = schemaProvider.getSchema(schemaName);
        if (schema == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/yaml"))
            .body(schema);
    }
}
