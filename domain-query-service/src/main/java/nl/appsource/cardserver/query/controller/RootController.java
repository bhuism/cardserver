package nl.appsource.cardserver.query.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.query.api.RootApi;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
public class RootController implements RootApi {

    private final Resource indexPage = new ClassPathResource("static/index.html");

    @Override
    public Mono<Resource> index() {
        log.debug("Getting index page");
        return Mono.just(indexPage);
    }

    @Override
    public Mono<Resource> indexHtml() {
        log.debug("Getting index HTML page");
        return Mono.just(indexPage);
    }
}
