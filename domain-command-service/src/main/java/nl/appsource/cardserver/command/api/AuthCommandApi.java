package nl.appsource.cardserver.command.api;

import nl.appsource.cardserver.contracts.model.UserDto;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import reactor.core.publisher.Mono;

@RequestMapping("/api/v1/auth")
public interface AuthCommandApi {

    @PostMapping("/load-user")
    Mono<UserDto> loadUser(@AuthenticationPrincipal Jwt jwt);
}
