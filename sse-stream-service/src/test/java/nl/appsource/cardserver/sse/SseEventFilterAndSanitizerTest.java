package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.OnlineUsersDto;
import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.contracts.model.PublicUserDto;
import nl.appsource.cardserver.contracts.model.ScreenOrientation;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.contracts.model.Theme;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.OperationType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SseEventFilterAndSanitizerTest {

    private final SseEventFilterAndSanitizer sanitizer = new SseEventFilterAndSanitizer();

    @Test
    void sanitizesOpponentUnplayedCardsAndDropsNonParticipants() {
        final Instant now = Instant.now();
        final GameDto game = new GameDto(
            "game-1", 10L, "p0", List.of("p0", "p1", "p2", "p3"), 0, Suit.Hearts,
            GameVariant.ROTTERDAMS, AiRisc.MEDIUM, null, 0, false, false,
            Map.of(1, true), List.of(Card.Kh), Map.of(Card.Ah, 0, Card.Kh, 1, Card.Qh, 1, Card.Jh, 2),
            Set.of(), now, now
        );
        final EventEnvelope<GameDto> envelope = new EventEnvelope<>("1-0", EntityType.GAME, "game-1", OperationType.UPSERT, 10L, game);

        final EventEnvelope<?> forP0 = sanitizer.filterAndSanitize(envelope, "p0").orElseThrow();
        final GameDto sanitizedP0 = assertInstanceOf(GameDto.class, forP0.payload());
        assertEquals(Map.of(Card.Ah, 0, Card.Kh, 1), sanitizedP0.playerCard());

        assertTrue(sanitizer.filterAndSanitize(envelope, "intruder").isEmpty());
    }

    @Test
    void stripsPiiForOtherUsersAndKeepsSelfFullUser() {
        final Instant now = Instant.now();
        final UserDto bob = new UserDto(
            "bob", 4L, "Bob", "Bob Secret", "bob@secret.com", "https://img", "keycloak", "sub-bob",
            false, GameVariant.AMSTERDAMS, ScreenOrientation.AUTO, Theme.DARK, AiRisc.MEDIUM, false,
            Set.of("alice"), now, now, now
        );
        final EventEnvelope<UserDto> envelope = new EventEnvelope<>("2-0", EntityType.USER, "bob", OperationType.UPSERT, 4L, bob);

        final EventEnvelope<?> selfView = sanitizer.filterAndSanitize(envelope, "bob").orElseThrow();
        assertInstanceOf(UserDto.class, selfView.payload());

        final EventEnvelope<?> peerView = sanitizer.filterAndSanitize(envelope, "alice").orElseThrow();
        final PublicUserDto publicUser = assertInstanceOf(PublicUserDto.class, peerView.payload());
        assertEquals("Bob", publicUser.displayName());
        assertEquals(4L, publicUser.version());
    }

    @Test
    void filtersBoomAndEphemeralMessageByMembershipAndRecipients() {
        final Instant now = Instant.now();
        final BoomDto boom = new BoomDto("boom-1", 2L, "p0", List.of("p0", "p1", "p2", "p3"), List.of(), 0, GameVariant.ROTTERDAMS, AiRisc.MEDIUM, now, now);
        final EventEnvelope<BoomDto> boomEnv = new EventEnvelope<>("3-0", EntityType.BOOM, "boom-1", OperationType.UPSERT, 2L, boom);
        assertTrue(sanitizer.filterAndSanitize(boomEnv, "p2").isPresent());
        assertFalse(sanitizer.filterAndSanitize(boomEnv, "other").isPresent());

        final UserMessageDto msg = new UserMessageDto("p0", Set.of("p1"), "Hello");
        final EventEnvelope<UserMessageDto> msgEnv = new EventEnvelope<>("4-0", EntityType.MESSAGE, "m1", OperationType.UPSERT, 0L, msg);
        assertTrue(sanitizer.filterAndSanitize(msgEnv, "p1").isPresent());
        assertTrue(sanitizer.filterAndSanitize(msgEnv, "p2").isEmpty());

        final Optional<EventEnvelope<?>> resync = sanitizer.filterAndSanitize(EventEnvelope.resync("5-0", "evicted"), "anyone");
        assertTrue(resync.isPresent());
        assertEquals(OperationType.RESYNC, resync.get().operation());

        final EventEnvelope<Void> deleteWithoutEntityType = new EventEnvelope<>("5-1", null, "unknown", OperationType.DELETE, 0L, null);
        assertTrue(sanitizer.filterAndSanitize(deleteWithoutEntityType, "anyone").isEmpty());
    }

    @Test
    void passesPresenceAndOnlineUsersEventsThrough() {
        final EventEnvelope<PresenceDto> presenceEnv = EventEnvelope.presence("6-0", "p1", true);
        final Optional<EventEnvelope<?>> filteredPresence = sanitizer.filterAndSanitize(presenceEnv, "p2");
        assertTrue(filteredPresence.isPresent());
        assertEquals(new PresenceDto("p1", true), assertInstanceOf(PresenceDto.class, filteredPresence.get().payload()));

        final EventEnvelope<OnlineUsersDto> onlineUsersEnv = EventEnvelope.onlineUsers(Set.of("p1", "p2"));
        final Optional<EventEnvelope<?>> filteredOnlineUsers = sanitizer.filterAndSanitize(onlineUsersEnv, "p2");
        assertTrue(filteredOnlineUsers.isPresent());
        assertEquals(new OnlineUsersDto(Set.of("p1", "p2")), assertInstanceOf(OnlineUsersDto.class, filteredOnlineUsers.get().payload()));
    }
}
