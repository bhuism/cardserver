package nl.appsource.cardserver.cdc;

import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.OperationType;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DcpDocumentMapperTest {

    private final DcpDocumentMapper mapper = new DcpDocumentMapper(JsonMapper.builder().build());

    @Test
    void mapsGameMutationToUpsertEnvelopeWithCasVersion() {
        final String json = """
            {
              "_class": "nl.appsource.cardserver.documents.entity.Game",
              "creator": "p1",
              "dealer": 1,
              "trump": "Hearts",
              "gameVariant": "rotterdams",
              "aiRisc": "medium",
              "players": ["p1", "p2", "p3", "p4"],
              "say": {"2": true},
              "turns": ["Ah", "Kh"],
              "playerCard": {"Ah": 0, "Kh": 1},
              "roemGeklopt": [0],
              "lastTrickOpen": false,
              "dealCounter": 2
            }
            """;

        final Optional<EventEnvelope<?>> result = mapper.mapMutation("game12345678", 987654L, json.getBytes(StandardCharsets.UTF_8));
        assertTrue(result.isPresent());
        final EventEnvelope<?> envelope = result.get();
        assertEquals(EntityType.GAME, envelope.entityType());
        assertEquals("game12345678", envelope.entityId());
        assertEquals(OperationType.UPSERT, envelope.operation());
        assertEquals(987654L, envelope.version());
        final GameDto game = assertInstanceOf(GameDto.class, envelope.payload());
        assertEquals(Suit.Hearts, game.trump());
        assertEquals(0, game.playerCard().get(Card.Ah));
        assertEquals(987654L, game.version());
    }

    @Test
    void mapsBoomAndUserMutationsAndIgnoresUnknownDocuments() {
        final String boomJson = """
            {
              "_class": "nl.appsource.cardserver.documents.entity.Boom",
              "creator": "p1",
              "dealer": 0,
              "gameVariant": "amsterdams",
              "players": ["p1", "p2", "p3", "p4"],
              "games": ["game1"]
            }
            """;
        final EventEnvelope<?> boomEnv = mapper.mapMutation("boom12345678", 10L, boomJson.getBytes(StandardCharsets.UTF_8)).orElseThrow();
        assertEquals(EntityType.BOOM, boomEnv.entityType());
        assertInstanceOf(BoomDto.class, boomEnv.payload());

        final String userJson = """
            {
              "_class": "nl.appsource.cardserver.documents.entity.User",
              "displayName": "Alice",
              "name": "Alice A",
              "email": "alice@example.com",
              "providerId": "keycloak",
              "subject": "sub-1",
              "invites": ["user-2"]
            }
            """;
        final EventEnvelope<?> userEnv = mapper.mapMutation("user12345678", 20L, userJson.getBytes(StandardCharsets.UTF_8)).orElseThrow();
        assertEquals(EntityType.USER, userEnv.entityType());
        final UserDto user = assertInstanceOf(UserDto.class, userEnv.payload());
        assertEquals("Alice", user.displayName());

        final String feedbackJson = """
            {
              "_class": "nl.appsource.cardserver.documents.entity.Feedback",
              "text": "Nice!"
            }
            """;
        assertTrue(mapper.mapMutation("feed12345678", 30L, feedbackJson.getBytes(StandardCharsets.UTF_8)).isEmpty());
    }

    @Test
    void mapsDeletionsByIdPrefix() {
        final EventEnvelope<Void> deleted = mapper.mapDeletion("game99999999", 55L).orElseThrow();
        assertEquals(EntityType.GAME, deleted.entityType());
        assertEquals(OperationType.DELETE, deleted.operation());
        assertEquals(55L, deleted.version());
        assertTrue(mapper.mapDeletion("unknown123", 1L).isEmpty());
    }
}
