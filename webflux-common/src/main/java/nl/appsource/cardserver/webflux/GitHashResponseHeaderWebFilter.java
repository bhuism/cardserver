package nl.appsource.cardserver.webflux;

import org.springframework.core.Ordered;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

public class GitHashResponseHeaderWebFilter implements WebFilter, Ordered {

    private final String headerName;
    private final String gitHash;

    public GitHashResponseHeaderWebFilter(final String headerName, final String gitHash) {
        this.headerName = headerName;
        this.gitHash = gitHash;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public Mono<Void> filter(final ServerWebExchange exchange, final WebFilterChain chain) {
        if (headerName != null && !headerName.isBlank() && gitHash != null && !gitHash.isBlank()) {
            exchange.getResponse().getHeaders().set(headerName, gitHash);
        }
        return chain.filter(exchange);
    }
}
