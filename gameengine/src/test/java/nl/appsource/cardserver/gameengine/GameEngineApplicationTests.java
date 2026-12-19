package nl.appsource.cardserver.gameengine;

import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.documents.entity.Game;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameEngineApplicationTests {

    @Test
    void sayAndPlayCardMutateGameState() {
        final Game game = new Game();
        game.setId("game-1");
        game.setDealer(0);
        game.setTrump(Suit.Hearts);
        game.setGameVariant(GameVariant.ROTTERDAMS);
        game.setPlayers(new ArrayList<>(List.of("p0", "p1", "p2", "p3")));
        game.setSay(new HashMap<>());
        game.setTurns(new ArrayList<>());
        game.setPlayerCard(new HashMap<>(Map.of(Card.Ah, 1, Card.Kh, 2)));

        final GameEngineRwImpl.UserMessenger noOp = new GameEngineRwImpl.UserMessenger() {
            @Override
            public Mono<Void> sendUserMessage(final String message) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> sendGameMessage(final String message) {
                return Mono.empty();
            }
        };

        final GameEngineRwImpl engineP1 = new GameEngineRwImpl("p1", game, noOp);
        StepVerifier.create(engineP1.say(true))
            .assertNext(updated -> assertTrue(Boolean.TRUE.equals(updated.getSay().get(1))))
            .verifyComplete();

        StepVerifier.create(engineP1.playCard(Card.Ah))
            .assertNext(updated -> assertEquals(List.of(Card.Ah), updated.getTurns()))
            .verifyComplete();
    }
}
