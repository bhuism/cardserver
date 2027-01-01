package nl.appsource.cardserver.command.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.command.api.UserCommandApi;
import nl.appsource.cardserver.command.service.UserCommandService;
import nl.appsource.cardserver.contracts.model.CreateInviteRequest;
import nl.appsource.cardserver.contracts.model.UpdatePreferencesRequest;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.security.PlayerIdResolver;
import nl.appsource.cardserver.webflux.ForbiddenException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
public class UserCommandController implements UserCommandApi {

    private final UserCommandService userCommandService;
    private final PlayerIdResolver playerIdResolver;

    public UserCommandController(
        final UserCommandService userCommandService,
        final PlayerIdResolver playerIdResolver
    ) {
        this.userCommandService = userCommandService;
        this.playerIdResolver = playerIdResolver;
    }

    @Override
    public Mono<UserDto> updatePreferences(final String userId, final Mono<UpdatePreferencesRequest> request, final Jwt jwt) {
        log.info("Updating user preferences for user {}", userId);
        return requireSelf(userId, jwt)
            .flatMap(playerId -> request.flatMap(updatePreferencesRequest ->
                userCommandService.updatePreferences(playerId, updatePreferencesRequest)
            ));
    }

    @Override
    public Mono<UserDto> createInvite(final String userId, final Mono<CreateInviteRequest> request, final Jwt jwt) {
        log.info("Creating invite for user {}", userId);
        return requireSelf(userId, jwt)
            .flatMap(playerId -> request.flatMap(createInviteRequest ->
                userCommandService.createInvite(playerId, createInviteRequest)
            ));
    }

    @Override
    public Mono<UserDto> deleteInvite(final String userId, final String targetUserId, final Jwt jwt) {
        log.info("Deleting invite {} for user {}", targetUserId, userId);
        return requireSelf(userId, jwt)
            .flatMap(playerId -> userCommandService.deleteInvite(playerId, targetUserId));
    }

    @Override
    public Mono<Void> sendMessage(final Mono<UserMessageDto> message, final Jwt jwt) {
        log.info("Sending user message");
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> message.flatMap(userMessageDto ->
                userCommandService.sendMessage(playerId, userMessageDto)
            ));
    }

    private Mono<String> requireSelf(final String userId, final Jwt jwt) {
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> {
                if (!playerId.equals(userId)) {
                    return Mono.error(new ForbiddenException("Cannot act on behalf of another user: " + userId));
                }
                return Mono.just(playerId);
            });
    }
}
