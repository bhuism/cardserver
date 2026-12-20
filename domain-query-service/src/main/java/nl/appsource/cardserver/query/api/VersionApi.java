package nl.appsource.cardserver.query.api;

import org.springframework.web.bind.annotation.GetMapping;
import reactor.core.publisher.Mono;

import java.util.Map;

public interface VersionApi {

    @GetMapping("/version.json")
    Mono<Map<String, String>> version();
}
