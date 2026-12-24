package nl.appsource.cardserver.sse;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;


@Slf4j
public class SseResponseHeadersWebFilter implements WebFilter, Ordered {

    static final String X_ACCEL_BUFFERING_HEADER = "X-Accel-Buffering";

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }

    @Override
    public Mono<Void> filter(final ServerWebExchange exchange, final WebFilterChain chain) {
        final String path = exchange.getRequest().getPath().pathWithinApplication().value();
        if (SseStreamApi.PATH_STREAM_EVENTS.equals(path)) {
            log.info("Setting SSE response headers for path: {}", path);
            final HttpHeaders headers = exchange.getResponse().getHeaders();
            headers.set(X_ACCEL_BUFFERING_HEADER, "no");
            headers.setCacheControl("no-cache");
        }
        return chain.filter(exchange);
    }
}
