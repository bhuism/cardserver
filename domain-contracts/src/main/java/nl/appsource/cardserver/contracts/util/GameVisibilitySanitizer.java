package nl.appsource.cardserver.contracts.util;

import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class GameVisibilitySanitizer {

    private GameVisibilitySanitizer() {
    }

    public static GameDto sanitize(final GameDto game, final String playerId) {
        if (game == null || game.completed()) {
            return game;
        }
        final List<String> players = game.players() == null ? List.of() : game.players();
        final int playerIndex = playerId == null ? -1 : players.indexOf(playerId);
        final Set<Card> playedCards = game.turns() == null ? Set.of() : Set.copyOf(game.turns());
        final Map<Card, Integer> sourceCards = game.playerCard() == null ? Map.of() : game.playerCard();
        final Map<Card, Integer> visibleCards = new LinkedHashMap<>();
        for (final Map.Entry<Card, Integer> entry : sourceCards.entrySet()) {
            final Integer ownerIndex = entry.getValue();
            if ((playerIndex >= 0 && ownerIndex != null && ownerIndex == playerIndex)
                || playedCards.contains(entry.getKey())) {
                visibleCards.put(entry.getKey(), ownerIndex);
            }
        }
        return game.withPlayerCard(visibleCards);
    }
}
