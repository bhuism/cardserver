package nl.appsource.cardserver.command.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.command.api.UserCommandApi;
import nl.appsource.cardserver.command.service.UserCommandService;
import nl.appsource.cardserver.contracts.model.CreateInviteRequest;
import nl.appsource.cardserver.contracts.model.UpdatePreferencesRequest;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.security.PlayerIdResolver;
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
    public Mono<UserDto> updatePreferences(final Mono<UpdatePreferencesRequest> request, final Jwt jwt) {
        log.info("Updating user preferences");
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> request.flatMap(updatePreferencesRequest ->
                userCommandService.updatePreferences(playerId, updatePreferencesRequest)
            ));
    }

    @Override
    public Mono<UserDto> createInvite(final Mono<CreateInviteRequest> request, final Jwt jwt) {
        log.info("Creating invite");
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> request.flatMap(createInviteRequest ->
                userCommandService.createInvite(playerId, createInviteRequest)
            ));
    }

    @Override
    public Mono<UserDto> deleteInvite(final String targetUserId, final Jwt jwt) {
        log.info("Deleting invite for user {}", targetUserId);
        return playerIdResolver.resolveCurrentPlayerId(jwt)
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
}
