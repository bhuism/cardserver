package nl.appsource.cardserver.documents;

import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.FeedbackDto;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.PublicUserDto;
import nl.appsource.cardserver.contracts.model.ScreenOrientation;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.contracts.model.Theme;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.documents.engine.GameEngineImpl;
import nl.appsource.cardserver.documents.entity.Boom;
import nl.appsource.cardserver.documents.entity.Feedback;
import nl.appsource.cardserver.documents.entity.Game;
import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.mapper.BoomDocumentMapper;
import nl.appsource.cardserver.documents.mapper.FeedbackDocumentMapper;
import nl.appsource.cardserver.documents.mapper.GameDocumentMapper;
import nl.appsource.cardserver.documents.mapper.UserDocumentMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentMappersTest {

    @Test
    void gameMapperPropagatesVersionAndFieldsBidirectionally() {
        final Instant now = Instant.parse("2026-01-01T10:00:00Z");
        final Game game = new Game();
        game.setId("game-1");
        game.setVersion(12345L);
        game.setCreator("p1");
        game.setCreated(now);
        game.setUpdated(now);
        game.setDealer(2);
        game.setTrump(Suit.Hearts);
        game.setGameVariant(GameVariant.ROTTERDAMS);
        game.setAiRisc(AiRisc.HIGH);
        game.setBoomId("boom-1");
        game.setDealCounter(3);
        game.setLastTrickOpen(true);
        game.setPlayers(new ArrayList<>(List.of("p1", "p2", "p3", "p4")));
        game.setSay(new HashMap<>(Map.of(3, true)));
        game.setTurns(new ArrayList<>(List.of(Card.Ah, Card.Kh)));
        game.setPlayerCard(new HashMap<>(Map.of(Card.Ah, 0, Card.Kh, 1)));
        game.setRoemGeklopt(new HashSet<>(Set.of(0)));

        final GameDto dto = GameDocumentMapper.toDto(game);
        assertEquals(12345L, dto.version());
        assertFalse(dto.completed());
        assertEquals(Suit.Hearts, dto.trump());

        final Game restored = GameDocumentMapper.toDocument(dto);
        assertEquals(game.getId(), restored.getId());
        assertEquals(game.getVersion(), restored.getVersion());
        assertEquals(game.getPlayerCard(), restored.getPlayerCard());
        assertEquals(game.getTurns(), restored.getTurns());
    }

    @Test
    void userMapperSeparatesPrivateAndPublicViews() {
        final User user = new User();
        user.setId("user-1");
        user.setVersion(77L);
        user.setDisplayName("Bob");
        user.setName("Bob Builder");
        user.setEmail("bob@example.com");
        user.setPhotoURL("https://example.com/bob.png");
        user.setProviderId("keycloak");
        user.setSubject("sub-bob");
        user.setGameVariant(GameVariant.AMSTERDAMS);
        user.setScreenOrientation(ScreenOrientation.LANDSCAPE);
        user.setTheme(Theme.LIGHT);
        user.setAiRisc(AiRisc.LOW);
        user.setInvites(new ArrayList<>(List.of("user-2")));

        final UserDto fullDto = UserDocumentMapper.toDto(user);
        assertEquals(77L, fullDto.version());
        assertEquals("bob@example.com", fullDto.email());
        assertEquals(Set.of("user-2"), fullDto.invites());

        final PublicUserDto publicDto = UserDocumentMapper.toPublicDto(user);
        assertEquals(77L, publicDto.version());
        assertEquals("Bob", publicDto.displayName());
        assertEquals("https://example.com/bob.png", publicDto.photoURL());
    }

    @Test
    void boomAndFeedbackMappersPreserveVersion() {
        final Boom boom = new Boom();
        boom.setId("boom-1");
        boom.setVersion(55L);
        boom.setCreator("p1");
        boom.setDealer(1);
        boom.setGameVariant(GameVariant.AMSTERDAMS);
        boom.setAiRisc(AiRisc.MEDIUM);
        boom.setPlayers(new ArrayList<>(List.of("p1", "p2", "p3", "p4")));
        boom.setGames(new ArrayList<>(List.of("game-1")));

        final BoomDto boomDto = BoomDocumentMapper.toDto(boom);
        assertEquals(55L, boomDto.version());
        assertEquals(boom.getGames(), BoomDocumentMapper.toDocument(boomDto).getGames());

        final Feedback feedback = new Feedback();
        feedback.setId("feed-1");
        feedback.setVersion(9L);
        feedback.setCreator("p1");
        feedback.setText("Great game!");

        final FeedbackDto feedbackDto = FeedbackDocumentMapper.toDto(feedback);
        assertEquals(9L, feedbackDto.version());
        assertEquals("Great game!", FeedbackDocumentMapper.toDocument(feedbackDto).getText());
    }

    @Test
    void gameEngineEvaluatesTrickWinnerAndRoemFromDto() {
        final Game game = new Game();
        game.setId("game-2");
        game.setDealer(0);
        game.setTrump(Suit.Hearts);
        game.setGameVariant(GameVariant.ROTTERDAMS);
        game.setPlayers(new ArrayList<>(List.of("p0", "p1", "p2", "p3")));
        game.setSay(new HashMap<>(Map.of(1, true)));
        game.setTurns(new ArrayList<>(List.of(Card.Ah, Card.Kh, Card.Qh, Card.Jh)));
        game.setPlayerCard(new HashMap<>(Map.of(Card.Ah, 1, Card.Kh, 2, Card.Qh, 3, Card.Jh, 0)));

        final GameEngineImpl engine = GameEngineImpl.fromDto(GameDocumentMapper.toDto(game));
        assertTrue(engine.isFullTrick());
        assertEquals(0, engine.determineTrickWinningPlayer(0));
        assertEquals(70, engine.calculateTrickRoem(0));
    }
}
