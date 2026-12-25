package nl.appsource.cardserver.contracts;

import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.GameEventType;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.OnlineUsersDto;
import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.contracts.model.PublicUserDto;
import nl.appsource.cardserver.contracts.model.ScreenOrientation;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.contracts.model.Theme;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.util.ContractUtils;
import nl.appsource.cardserver.contracts.util.IdType;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DomainContractsSerializationTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void gameDtoRoundTrip() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final GameDto original = new GameDto(
            "game12345678",
            42L,
            "player-1",
            List.of("player-1", "player-2", "player-3", "player-4"),
            0,
            Suit.Hearts,
            GameVariant.ROTTERDAMS,
            AiRisc.MEDIUM,
            "boom12345678",
            1,
            false,
            false,
            Map.of(1, true),
            List.of(Card.Ah, Card.Kh),
            Map.of(Card.Ah, 0, Card.Kh, 1),
            Set.of(0),
            now,
            now
        );

        final String json = jsonMapper.writeValueAsString(original);
        assertTrue(json.contains("\"rotterdams\""));
        assertTrue(json.contains("\"medium\""));
        assertTrue(json.contains("\"version\":42"));

        final GameDto restored = jsonMapper.readValue(json, GameDto.class);
        assertEquals(original, restored);
    }

    @Test
    void userDtoToPublicUserStripsPii() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final UserDto user = new UserDto(
            "user-1",
            7L,
            "Alice",
            "Alice Example",
            "alice@example.com",
            "https://example.com/a.png",
            "keycloak",
            "sub-123",
            false,
            GameVariant.AMSTERDAMS,
            ScreenOrientation.AUTO,
            Theme.DARK,
            AiRisc.HIGH,
            true,
            Set.of("user-2"),
            now,
            now,
            now
        );

        final PublicUserDto publicUser = user.toPublicUser();
        final String json = jsonMapper.writeValueAsString(publicUser);
        assertFalse(json.contains("alice@example.com"));
        assertFalse(json.contains("sub-123"));
        assertFalse(json.contains("invites"));
        assertEquals("Alice", publicUser.displayName());
        assertEquals(7L, publicUser.version());
    }

    @Test
    void gameEventCommandRoundTrip() {
        final UUID id = UUID.randomUUID();
        final GameEventCommand cmd = new GameEventCommand(
            id,
            "game-1",
            "player-1",
            GameEventType.PLAY_CARD,
            Card.Jh,
            null,
            1000L
        );

        final String json = jsonMapper.writeValueAsString(cmd);
        assertTrue(json.contains("\"play_card\""));
        final GameEventCommand restored = jsonMapper.readValue(json, GameEventCommand.class);
        assertEquals(cmd, restored);
    }

    @Test
    void contractUtilsIdGenAndAiDetection() {
        final String gameId = ContractUtils.idGen(IdType.GAME, 16);
        assertTrue(gameId.startsWith("game"));
        assertEquals(20, gameId.length());
        assertThrows(IllegalArgumentException.class, () -> ContractUtils.idGen(IdType.GAME, 4));
        assertTrue(ContractUtils.isAiPlayer("2ab5fd69a2796c4740380cd98eb7"));
        assertFalse(ContractUtils.isAiPlayer("human-player"));
    }

    @Test
    void presenceAndOnlineUsersDtoRoundTrip() {
        final PresenceDto presence = new PresenceDto("user-1", true);
        final String presenceJson = jsonMapper.writeValueAsString(presence);
        assertEquals(presence, jsonMapper.readValue(presenceJson, PresenceDto.class));

        final OnlineUsersDto onlineUsers = new OnlineUsersDto(Set.of("user-1", "user-2"));
        final String onlineUsersJson = jsonMapper.writeValueAsString(onlineUsers);
        assertEquals(onlineUsers, jsonMapper.readValue(onlineUsersJson, OnlineUsersDto.class));
        assertEquals(Set.of(), new OnlineUsersDto(null).userIds());
    }
}
