package nl.appsource.cardserver.contracts.model;

public sealed interface UserProfileDto permits UserDto, PublicUserDto {

    String id();

    long version();

    String displayName();

    String name();

    String photoURL();
}
