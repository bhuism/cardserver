package nl.appsource.cardserver.sse;

import java.time.Instant;

public record SseSession(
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

    public SseSession withLastEventId(final String newLastEventId, final Instant activityAt) {
        return new SseSession(
            sessionId,
            playerId,
            subject,
            nodeId,
            newLastEventId,
            connectedAt,
            activityAt,
            expiresAt,
            SseSessionStatus.ACTIVE
        );
    }

    public SseSession withHeartbeat(final Instant activityAt) {
        return new SseSession(
            sessionId,
            playerId,
            subject,
            nodeId,
            lastEventId,
            connectedAt,
            activityAt,
            expiresAt,
            SseSessionStatus.ACTIVE
        );
    }

    public SseSession withDisconnected(final Instant activityAt) {
        return new SseSession(
            sessionId,
            playerId,
            subject,
            nodeId,
            lastEventId,
            connectedAt,
            activityAt,
            expiresAt,
            SseSessionStatus.DISCONNECTED
        );
    }

    public SseSession withResumed(
        final String newNodeId,
        final String effectiveLastEventId,
        final Instant activityAt,
        final Instant newExpiresAt
    ) {
        return new SseSession(
            sessionId,
            playerId,
            subject,
            newNodeId,
            effectiveLastEventId,
            connectedAt,
            activityAt,
            newExpiresAt,
            SseSessionStatus.ACTIVE
        );
    }
}
