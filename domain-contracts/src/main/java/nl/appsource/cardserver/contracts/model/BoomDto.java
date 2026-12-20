package nl.appsource.cardserver.contracts.model;

import java.time.Instant;
import java.util.List;

public record BoomDto(
    String id,
    long version,
    String creator,
    List<String> players,
    List<String> games,
    int dealer,
    GameVariant gameVariant,
    AiRisc aiRisc,
    Instant created,
    Instant updated
) {

    public BoomDto {
        players = players == null ? List.of() : List.copyOf(players);
        games = games == null ? List.of() : List.copyOf(games);
    }
}
