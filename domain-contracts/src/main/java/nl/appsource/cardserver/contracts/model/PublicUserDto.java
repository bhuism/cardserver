package nl.appsource.cardserver.contracts.model;

public record PublicUserDto(
    String id,
    long version,
    String displayName,
    String name,
    String photoURL
) implements UserProfileDto {
}
