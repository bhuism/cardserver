package nl.appsource.cardserver.command.controller;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.command.api.AuthCommandApi;
import nl.appsource.cardserver.command.service.UserCommandService;
import nl.appsource.cardserver.contracts.model.UserDto;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@Slf4j
@RestController
public class AuthCommandController implements AuthCommandApi {

    private final UserCommandService userCommandService;

    public AuthCommandController(final UserCommandService userCommandService) {
        this.userCommandService = userCommandService;
    }

    @Override
    public Mono<UserDto> loadUser(final Jwt jwt) {
        log.debug("Loading user from authentication token");
        return userCommandService.loadUser(jwt);
    }
}
