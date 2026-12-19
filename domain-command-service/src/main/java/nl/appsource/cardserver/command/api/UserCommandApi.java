package nl.appsource.cardserver.command.api;

import jakarta.validation.Valid;
import nl.appsource.cardserver.contracts.model.CreateInviteRequest;
import nl.appsource.cardserver.contracts.model.UpdatePreferencesRequest;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import reactor.core.publisher.Mono;

@RequestMapping("/api/v1/users")
public interface UserCommandApi {

    @PutMapping("/me/preferences")
    Mono<UserDto> updatePreferences(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody UpdatePreferencesRequest request
    );

    @PostMapping("/me/invites")
    Mono<UserDto> createInvite(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody CreateInviteRequest request
    );

    @DeleteMapping("/me/invites/{targetUserId}")
    Mono<UserDto> deleteInvite(
        @AuthenticationPrincipal Jwt jwt,
        @PathVariable("targetUserId") String targetUserId
    );

    @PostMapping("/messages")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Mono<Void> sendMessage(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody UserMessageDto message
    );
}
