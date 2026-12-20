package nl.appsource.cardserver.query.api;

import nl.appsource.cardserver.contracts.model.InvitesDto;
import nl.appsource.cardserver.contracts.model.PublicUserDto;
import nl.appsource.cardserver.contracts.model.UserDto;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RequestMapping("/api/v1/users")
public interface UserQueryApi {

    @GetMapping("/me")
    Mono<UserDto> getSelf(@AuthenticationPrincipal Jwt jwt);

    @GetMapping("/{userId}")
    Mono<PublicUserDto> getUser(@PathVariable("userId") String userId);

    @GetMapping("/me/friends")
    Flux<PublicUserDto> getFriends(@AuthenticationPrincipal Jwt jwt);

    @GetMapping("/me/invites")
    Mono<InvitesDto> getInvites(@AuthenticationPrincipal Jwt jwt);
}
