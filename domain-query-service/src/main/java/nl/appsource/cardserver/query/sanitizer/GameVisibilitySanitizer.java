package nl.appsource.cardserver.query.sanitizer;

import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Component
public class GameVisibilitySanitizer {

    public GameDto sanitizeForPlayer(final GameDto game, final String playerId) {
        if (game.completed()) {
            return game;
        }
        final int playerIndex = game.players().indexOf(playerId);
        final Set<Card> playedCards = Set.copyOf(game.turns());
        final Map<Card, Integer> visibleCards = new LinkedHashMap<>();
        for (final Map.Entry<Card, Integer> entry : game.playerCard().entrySet()) {
            final boolean ownedByRequester = playerIndex >= 0 && Integer.valueOf(playerIndex).equals(entry.getValue());
            final boolean alreadyPlayed = playedCards.contains(entry.getKey());
            if (ownedByRequester || alreadyPlayed) {
                visibleCards.put(entry.getKey(), entry.getValue());
            }
        }
        return game.withPlayerCard(visibleCards);
    }
}
