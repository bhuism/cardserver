package nl.appsource.cardserver.query.sanitizer;

import nl.appsource.cardserver.contracts.model.GameDto;
import org.springframework.stereotype.Component;

@Component
public class GameVisibilitySanitizer {

    public GameDto sanitizeForPlayer(final GameDto game, final String playerId) {
        return nl.appsource.cardserver.contracts.util.GameVisibilitySanitizer.sanitize(game, playerId);
    }
}
