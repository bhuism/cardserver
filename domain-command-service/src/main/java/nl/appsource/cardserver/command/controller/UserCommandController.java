package nl.appsource.cardserver.command.controller;

import nl.appsource.cardserver.command.api.UserCommandApi;
import nl.appsource.cardserver.command.service.UserCommandService;
import nl.appsource.cardserver.contracts.model.CreateInviteRequest;
import nl.appsource.cardserver.contracts.model.UpdatePreferencesRequest;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
public class UserCommandController implements UserCommandApi {

    private final UserCommandService userCommandService;
    private final JwtClaimExtractor claimExtractor;

    public UserCommandController(
        final UserCommandService userCommandService,
        final JwtClaimExtractor claimExtractor
    ) {
        this.userCommandService = userCommandService;
        this.claimExtractor = claimExtractor;
    }

    @Override
    public Mono<UserDto> updatePreferences(final Mono<UpdatePreferencesRequest> request, final Jwt jwt) {
        return request.flatMap(updatePreferencesRequest ->
            userCommandService.updatePreferences(claimExtractor.extractPlayerId(jwt), updatePreferencesRequest)
        );
    }

    @Override
    public Mono<UserDto> createInvite(final Mono<CreateInviteRequest> request, final Jwt jwt) {
        return request.flatMap(createInviteRequest ->
            userCommandService.createInvite(claimExtractor.extractPlayerId(jwt), createInviteRequest)
        );
    }

    @Override
    public Mono<UserDto> deleteInvite(final String targetUserId, final Jwt jwt) {
        return userCommandService.deleteInvite(claimExtractor.extractPlayerId(jwt), targetUserId);
    }

    @Override
    public Mono<Void> sendMessage(final Mono<UserMessageDto> message, final Jwt jwt) {
        return message.flatMap(userMessageDto ->
            userCommandService.sendMessage(claimExtractor.extractPlayerId(jwt), userMessageDto)
        );
    }
}
