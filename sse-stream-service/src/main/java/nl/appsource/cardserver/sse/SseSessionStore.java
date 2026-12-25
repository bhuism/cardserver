package nl.appsource.cardserver.sse;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;

public interface SseSessionStore {

    Mono<SseSession> openOrResume(
        String requestedSessionId,
        String playerId,
        String subject,
        String requestedLastEventId,
        Instant expiresAt
    );

    Mono<SseSession> findById(String sessionId);

    Flux<SseSession> findAll();

    Flux<SseSession> findActiveByPlayerId(String playerId);

    Flux<String> findOnlinePlayerIds();

    Mono<Void> recordEvent(String sessionId, String eventId);

    Mono<Void> touch(String sessionId);

    Mono<Void> disconnect(String sessionId, String playerId);
}
