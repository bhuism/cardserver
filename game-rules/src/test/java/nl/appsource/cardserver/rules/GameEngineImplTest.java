package nl.appsource.cardserver.rules;

import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.Suit;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameEngineImplTest {

    @Test
    void gameEngineEvaluatesTrickWinnerAndRoemFromDto() {
        final GameDto gameDto = new GameDto(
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
            false,
            Map.of(1, true),
            List.of(Card.Ah, Card.Kh, Card.Qh, Card.Jh),
            Map.of(Card.Ah, 1, Card.Kh, 2, Card.Qh, 3, Card.Jh, 0),
            Set.of(),
            Instant.now(),
            Instant.now()
        );

        final GameEngineImpl engine = GameEngineImpl.fromDto(gameDto);
        assertTrue(engine.isFullTrick());
        assertEquals(0, engine.determineTrickWinningPlayer(0));
        assertEquals(70, engine.calculateTrickRoem(0));
    }
}
