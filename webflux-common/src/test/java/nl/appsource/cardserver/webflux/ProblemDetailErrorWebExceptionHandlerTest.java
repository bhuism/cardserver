package nl.appsource.cardserver.webflux;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProblemDetailErrorWebExceptionHandlerTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final ProblemDetailErrorWebExceptionHandler handler = new ProblemDetailErrorWebExceptionHandler(jsonMapper);

    @Test
    void rendersNotFoundAsRfc7807ProblemDetail() {
        final MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/games/missing").build());

        StepVerifier.create(handler.handle(exchange, new NotFoundException("Game missing")))
            .verifyComplete();

        assertEquals(HttpStatus.NOT_FOUND, exchange.getResponse().getStatusCode());
        assertEquals(MediaType.APPLICATION_PROBLEM_JSON, exchange.getResponse().getHeaders().getContentType());

        final String body = exchange.getResponse().getBodyAsString().block();
        final JsonNode node = jsonMapper.readTree(body);
        assertEquals(404, node.get("status").asInt());
        assertEquals("Not Found", node.get("title").asText());
        assertEquals("Game missing", node.get("detail").asText());
        assertEquals("/api/v1/games/missing", node.get("instance").asText());
    }

    @Test
    void rendersConflictAndForbiddenAndInternalServerError() {
        final MockServerWebExchange conflictExchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/booms/1/play").build());
        StepVerifier.create(handler.handle(conflictExchange, new ConflictException("CAS mismatch")))
            .verifyComplete();
        assertEquals(HttpStatus.CONFLICT, conflictExchange.getResponse().getStatusCode());

        final MockServerWebExchange forbiddenExchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/games/1").build());
        StepVerifier.create(handler.handle(forbiddenExchange, new ForbiddenException("Not a player")))
            .verifyComplete();
        assertEquals(HttpStatus.FORBIDDEN, forbiddenExchange.getResponse().getStatusCode());

        final MockServerWebExchange errorExchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/fail").build());
        StepVerifier.create(handler.handle(errorExchange, new RuntimeException("boom")))
            .verifyComplete();
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, errorExchange.getResponse().getStatusCode());
    }
}
