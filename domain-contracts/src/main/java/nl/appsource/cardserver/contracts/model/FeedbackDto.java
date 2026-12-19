package nl.appsource.cardserver.contracts.model;

import java.time.Instant;

public record FeedbackDto(
    String id,
    long version,
    String creator,
    String text,
    Instant created
) {
}
