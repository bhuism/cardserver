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
    public Mono<UserDto> updatePreferences(final Jwt jwt, final UpdatePreferencesRequest request) {
        return userCommandService.updatePreferences(claimExtractor.extractPlayerId(jwt), request);
    }

    @Override
    public Mono<UserDto> createInvite(final Jwt jwt, final CreateInviteRequest request) {
        return userCommandService.createInvite(claimExtractor.extractPlayerId(jwt), request);
    }

    @Override
    public Mono<UserDto> deleteInvite(final Jwt jwt, final String targetUserId) {
        return userCommandService.deleteInvite(claimExtractor.extractPlayerId(jwt), targetUserId);
    }

    @Override
    public Mono<Void> sendMessage(final Jwt jwt, final UserMessageDto message) {
        return userCommandService.sendMessage(claimExtractor.extractPlayerId(jwt), message);
    }
}
