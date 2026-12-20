package nl.appsource.cardserver.query.controller;

import nl.appsource.cardserver.query.api.VersionApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Map;

@RestController
public class VersionController implements VersionApi {

    private final String applicationName;

    public VersionController(@Value("${spring.application.name:domain-query-service}") final String applicationName) {
        this.applicationName = applicationName;
    }

    @Override
    public Mono<Map<String, String>> version() {
        return Mono.just(Map.of("service", applicationName));
    }
}
