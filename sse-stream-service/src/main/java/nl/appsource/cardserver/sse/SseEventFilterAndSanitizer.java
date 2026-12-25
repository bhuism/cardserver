package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.OnlineUsersDto;
import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.security.AuthorizationPredicates;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
public class SseEventFilterAndSanitizer {

    public Optional<EventEnvelope<?>> filterAndSanitize(final EventEnvelope<?> envelope, final String playerId) {
        if (envelope == null) {
            return Optional.empty();
        }
        if (envelope.operation() == OperationType.RESYNC || envelope.operation() == OperationType.DELETE) {
            return Optional.of(envelope);
        }
        if (envelope.entityType() == null || envelope.payload() == null) {
            return Optional.empty();
        }

        return switch (envelope.entityType()) {
            case GAME -> sanitizeGame(envelope, playerId);
            case BOOM -> filterBoom(envelope, playerId);
            case USER -> sanitizeUser(envelope, playerId);
            case MESSAGE -> filterMessage(envelope, playerId);
            case PRESENCE -> filterPresence(envelope);
            case ONLINE_USERS -> filterOnlineUsers(envelope);
            default -> Optional.empty();
        };
    }

    private Optional<EventEnvelope<?>> sanitizeGame(final EventEnvelope<?> envelope, final String playerId) {
        if (!(envelope.payload() instanceof GameDto game)) {
            return Optional.empty();
        }
        if (!AuthorizationPredicates.isPlayerInGame(playerId, game.players(), game.creator())) {
            return Optional.empty();
        }
        if (game.completed()) {
            return Optional.of(envelope);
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
        return Optional.of(envelope.withPayload(game.withPlayerCard(visibleCards)));
    }

    private Optional<EventEnvelope<?>> filterBoom(final EventEnvelope<?> envelope, final String playerId) {
        if (!(envelope.payload() instanceof BoomDto boom)) {
            return Optional.empty();
        }
        if (!AuthorizationPredicates.isPlayerInGame(playerId, boom.players(), boom.creator())) {
            return Optional.empty();
        }
        return Optional.of(envelope);
    }

    private Optional<EventEnvelope<?>> sanitizeUser(final EventEnvelope<?> envelope, final String playerId) {
        if (!(envelope.payload() instanceof UserDto user)) {
            return Optional.empty();
        }
        if (AuthorizationPredicates.isSelf(playerId, user.id())) {
            return Optional.of(envelope);
        }
        return Optional.of(envelope.withPayload(user.toPublicUser()));
    }

    private Optional<EventEnvelope<?>> filterMessage(final EventEnvelope<?> envelope, final String playerId) {
        if (!(envelope.payload() instanceof UserMessageDto message)) {
            return Optional.empty();
        }
        if (!AuthorizationPredicates.isRecipient(playerId, message.recipients())) {
            return Optional.empty();
        }
        return Optional.of(envelope);
    }

    private Optional<EventEnvelope<?>> filterPresence(final EventEnvelope<?> envelope) {
        if (!(envelope.payload() instanceof PresenceDto)) {
            return Optional.empty();
        }
        return Optional.of(envelope);
    }

    private Optional<EventEnvelope<?>> filterOnlineUsers(final EventEnvelope<?> envelope) {
        if (!(envelope.payload() instanceof OnlineUsersDto)) {
            return Optional.empty();
        }
        return Optional.of(envelope);
    }
}
