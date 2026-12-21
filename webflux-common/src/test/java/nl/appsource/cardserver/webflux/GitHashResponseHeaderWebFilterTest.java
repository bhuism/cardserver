package nl.appsource.cardserver.webflux;

import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GitHashResponseHeaderWebFilterTest {

    private static final WebFilterChain NO_OP_CHAIN = exchange -> Mono.empty();

    @Test
    void addsGitHashHeaderToResponse() {
        final GitHashResponseHeaderWebFilter filter = new GitHashResponseHeaderWebFilter(
            CardserverWebFluxProperties.DEFAULT_GIT_HASH_HEADER_NAME,
            "739772a9abcdef"
        );
        final MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/games").build());

        StepVerifier.create(filter.filter(exchange, NO_OP_CHAIN))
            .verifyComplete();

        assertEquals(Ordered.HIGHEST_PRECEDENCE, filter.getOrder());
        assertEquals("739772a9abcdef", exchange.getResponse().getHeaders().getFirst("CardServerVersion"));
    }

    @Test
    void skipsHeaderWhenGitHashIsBlankOrNull() {
        final GitHashResponseHeaderWebFilter filter = new GitHashResponseHeaderWebFilter(
            CardserverWebFluxProperties.DEFAULT_GIT_HASH_HEADER_NAME,
            "   "
        );
        final MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/games").build());

        StepVerifier.create(filter.filter(exchange, NO_OP_CHAIN))
            .verifyComplete();

        assertNull(exchange.getResponse().getHeaders().getFirst("CardServerVersion"));
    }
}
