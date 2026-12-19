package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.events.EventEnvelope;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import reactor.core.publisher.Flux;

@RequestMapping("/api/v1/stream")
public interface SseStreamApi {

    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    Flux<ServerSentEvent<EventEnvelope<?>>> streamEvents(
        @AuthenticationPrincipal Jwt jwt,
        @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId
    );
}
