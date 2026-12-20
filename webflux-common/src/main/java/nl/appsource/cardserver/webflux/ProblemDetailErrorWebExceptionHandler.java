package nl.appsource.cardserver.webflux;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Order(-2)
public class ProblemDetailErrorWebExceptionHandler implements WebExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ProblemDetailErrorWebExceptionHandler.class);

    private final JsonMapper jsonMapper;

    public ProblemDetailErrorWebExceptionHandler(final JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public Mono<Void> handle(final ServerWebExchange exchange, final Throwable ex) {
        final ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.error(ex);
        }

        final ProblemDetail problem = toProblemDetail(exchange, ex);
        response.setStatusCode(HttpStatusCode.valueOf(problem.getStatus()));
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);

        final byte[] body = jsonMapper.writeValueAsString(problem).getBytes(StandardCharsets.UTF_8);
        final DataBuffer buffer = response.bufferFactory().wrap(body);
        return response.writeWith(Mono.just(buffer));
    }

    private ProblemDetail toProblemDetail(final ServerWebExchange exchange, final Throwable ex) {
        final ProblemDetail problem;
        if (ex instanceof CardserverException cardserverException) {
            problem = ProblemDetail.forStatusAndDetail(cardserverException.getStatus(), cardserverException.getMessage());
            problem.setTitle(cardserverException.getTitle());
            problem.setType(cardserverException.getType());
        } else if (ex instanceof WebExchangeBindException bindException) {
            problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Validation failed");
            problem.setTitle("Bad Request");
            final List<Map<String, String>> errors = bindException.getFieldErrors().stream()
                .map(error -> Map.of(
                    "field", error.getField(),
                    "message", error.getDefaultMessage() == null ? "invalid" : error.getDefaultMessage()
                ))
                .toList();
            problem.setProperty("errors", errors);
        } else if (ex instanceof ServerWebInputException inputException) {
            problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, inputException.getReason());
            problem.setTitle("Bad Request");
        } else if (ex instanceof ResponseStatusException statusException) {
            problem = ProblemDetail.forStatusAndDetail(statusException.getStatusCode(), statusException.getReason());
            problem.setTitle(HttpStatus.resolve(statusException.getStatusCode().value()) != null
                ? HttpStatus.resolve(statusException.getStatusCode().value()).getReasonPhrase()
                : "Error");
        } else if (isOptimisticLockingFailure(ex)) {
            problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Concurrent modification detected; please refresh and retry");
            problem.setTitle("Conflict");
        } else if (isAccessDenied(ex)) {
            problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "Access denied");
            problem.setTitle("Forbidden");
        } else if (ex instanceof IllegalArgumentException illegalArgumentException) {
            problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, illegalArgumentException.getMessage());
            problem.setTitle("Bad Request");
        } else {
            LOG.error("Unhandled exception on {}", exchange.getRequest().getPath(), ex);
            problem = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");
            problem.setTitle("Internal Server Error");
        }
        problem.setInstance(URI.create(exchange.getRequest().getPath().value()));
        return problem;
    }

    private boolean isOptimisticLockingFailure(final Throwable ex) {
        Class<?> type = ex.getClass();
        while (type != null) {
            if ("org.springframework.dao.OptimisticLockingFailureException".equals(type.getName())
                || "com.couchbase.client.core.error.CasMismatchException".equals(type.getName())) {
                return true;
            }
            type = type.getSuperclass();
        }
        return false;
    }

    private boolean isAccessDenied(final Throwable ex) {
        Class<?> type = ex.getClass();
        while (type != null) {
            if ("org.springframework.security.access.AccessDeniedException".equals(type.getName())) {
                return true;
            }
            type = type.getSuperclass();
        }
        return false;
    }
}
