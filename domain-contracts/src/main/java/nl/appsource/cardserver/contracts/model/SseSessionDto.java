package nl.appsource.cardserver.contracts.model;

import java.time.Instant;

public record SseSessionDto(
    String sessionId,
    String playerId,
    String subject,
    String nodeId,
    String lastEventId,
    Instant connectedAt,
    Instant lastActivityAt,
    Instant expiresAt,
    SseSessionStatus status
) {
}
