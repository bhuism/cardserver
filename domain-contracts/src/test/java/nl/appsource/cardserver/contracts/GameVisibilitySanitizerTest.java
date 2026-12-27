package nl.appsource.cardserver.contracts;

import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.contracts.util.GameVisibilitySanitizer;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameVisibilitySanitizerTest {

    @Test
    void stripsUnplayedOpponentCardsAndKeepsOwnAndPlayedCards() {
        final GameDto game = new GameDto(
            "game-1",
            1L,
            "p0",
            List.of("p0", "p1", "p2", "p3"),
            0,
            Suit.Hearts,
            GameVariant.ROTTERDAMS,
            AiRisc.MEDIUM,
            null,
            0,
            false,
            false,
            Map.of(0, true),
            List.of(Card.Kh),
            Map.of(Card.Ah, 0, Card.Kh, 1, Card.Qh, 1, Card.Jh, 2),
            Set.of(),
            Instant.now(),
            Instant.now()
        );

        final GameDto sanitized = GameVisibilitySanitizer.sanitize(game, "p0");
        assertEquals(Map.of(Card.Ah, 0, Card.Kh, 1), sanitized.playerCard());
    }

    @Test
    void revealsAllCardsWhenCompletedAndHandlesNullGame() {
        assertNull(GameVisibilitySanitizer.sanitize(null, "p0"));

        final GameDto completed = new GameDto(
            "game-2",
            1L,
            "p0",
            List.of("p0", "p1", "p2", "p3"),
            0,
            Suit.Hearts,
            GameVariant.ROTTERDAMS,
            AiRisc.MEDIUM,
            null,
            0,
            false,
            true,
            Map.of(0, true),
            List.of(),
            Map.of(Card.Ah, 0, Card.Kh, 1),
            Set.of(),
            Instant.now(),
            Instant.now()
        );

        final GameDto sanitized = GameVisibilitySanitizer.sanitize(completed, "p0");
        assertEquals(2, sanitized.playerCard().size());
        assertTrue(sanitized.playerCard().containsKey(Card.Kh));
    }
}
