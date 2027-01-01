package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.OnlineUsersDto;
import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.contracts.util.GameVisibilitySanitizer;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.security.AuthorizationPredicates;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class SseEventFilterAndSanitizer {

    public Optional<EventEnvelope<?>> filterAndSanitize(final EventEnvelope<?> envelope, final String playerId) {
        if (envelope == null) {
            return Optional.empty();
        }
        if (envelope.operation() == OperationType.RESYNC) {
            return Optional.of(envelope);
        }
        if (envelope.operation() == OperationType.DELETE) {
            return envelope.entityType() == null ? Optional.empty() : Optional.of(envelope);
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
        final GameDto sanitized = GameVisibilitySanitizer.sanitize(game, playerId);
        return Optional.of(sanitized == game ? envelope : envelope.withPayload(sanitized));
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
