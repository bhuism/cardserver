package nl.appsource.cardserver.contracts.model;

import java.util.Set;

public record OnlineUsersDto(
    Set<String> userIds
) {

    public OnlineUsersDto {
        userIds = userIds == null ? Set.of() : Set.copyOf(userIds);
    }
}
