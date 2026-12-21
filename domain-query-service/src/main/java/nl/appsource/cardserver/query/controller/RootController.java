package nl.appsource.cardserver.query.controller;

import nl.appsource.cardserver.query.api.RootApi;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
public class RootController implements RootApi {

    private final Resource indexHtml = new ClassPathResource("static/index.html");

    @Override
    public Mono<ResponseEntity<Resource>> index() {
        return Mono.just(ResponseEntity.ok()
            .contentType(MediaType.TEXT_HTML)
            .body(indexHtml));
    }
}
