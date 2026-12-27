package nl.appsource.cardserver.contracts.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record GameDto(
    String id,
    long version,
    String creator,
    List<String> players,
    int dealer,
    Suit trump,
    GameVariant gameVariant,
    AiRisc aiRisc,
    String boomId,
    int dealCounter,
    boolean lastTrickOpen,
    boolean completed,
    Map<Integer, Boolean> say,
    List<Card> turns,
    Map<Card, Integer> playerCard,
    Set<Integer> roemGeklopt,
    Instant created,
    Instant updated
) implements GameState {

    public GameDto {
        players = players == null ? List.of() : List.copyOf(players);
        say = say == null ? Map.of() : Map.copyOf(say);
        turns = turns == null ? List.of() : List.copyOf(turns);
        playerCard = playerCard == null ? Map.of() : Map.copyOf(playerCard);
        roemGeklopt = roemGeklopt == null ? Set.of() : Set.copyOf(roemGeklopt);
    }

    public GameDto withPlayerCard(final Map<Card, Integer> sanitizedPlayerCard) {
        return new GameDto(
            id,
            version,
            creator,
            players,
            dealer,
            trump,
            gameVariant,
            aiRisc,
            boomId,
            dealCounter,
            lastTrickOpen,
            completed,
            say,
            turns,
            sanitizedPlayerCard,
            roemGeklopt,
            created,
            updated
        );
    }
}
