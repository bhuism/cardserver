package nl.appsource.cardserver.webflux;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OpenApiSchemaController {

    private final OpenApiSchemaProvider schemaProvider = new OpenApiSchemaProvider();

    @GetMapping(value = "/schema/{schemaName}", produces = "application/yaml")
    public ResponseEntity<String> getSchema(@PathVariable final String schemaName) {
        final String schema = schemaProvider.getSchema(schemaName);
        if (schema == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("application/yaml"))
            .body(schema);
    }
}
