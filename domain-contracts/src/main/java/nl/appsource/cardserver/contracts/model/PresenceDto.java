package nl.appsource.cardserver.contracts.model;

public record PresenceDto(
    String userId,
    boolean online
) {
}
