package nl.appsource.cardserver.query.controller;

import nl.appsource.cardserver.query.api.RootApi;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
public class RootController implements RootApi {

    private final Resource indexPage = new ClassPathResource("static/index.html");

    @Override
    public Mono<Resource> index() {
        return Mono.just(indexPage);
    }

    @Override
    public Mono<Resource> indexHtml() {
        return Mono.just(indexPage);
    }
}
