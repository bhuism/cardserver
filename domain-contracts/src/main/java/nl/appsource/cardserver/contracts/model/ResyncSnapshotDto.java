package nl.appsource.cardserver.contracts.model;

import java.util.List;

public record ResyncSnapshotDto(
    UserDto self,
    List<PublicUserDto> users,
    List<GameDto> games,
    List<BoomDto> booms,
    InvitesDto invites,
    String latestEventId
) {

    public ResyncSnapshotDto {
        users = users == null ? List.of() : List.copyOf(users);
        games = games == null ? List.of() : List.copyOf(games);
        booms = booms == null ? List.of() : List.copyOf(booms);
    }
}
