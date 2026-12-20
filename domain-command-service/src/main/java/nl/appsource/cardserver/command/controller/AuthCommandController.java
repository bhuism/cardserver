package nl.appsource.cardserver.command.controller;

import nl.appsource.cardserver.command.api.AuthCommandApi;
import nl.appsource.cardserver.command.service.UserCommandService;
import nl.appsource.cardserver.contracts.model.UserDto;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
public class AuthCommandController implements AuthCommandApi {

    private final UserCommandService userCommandService;

    public AuthCommandController(final UserCommandService userCommandService) {
        this.userCommandService = userCommandService;
    }

    @Override
    public Mono<UserDto> loadUser(final Jwt jwt) {
        return userCommandService.loadUser(jwt);
    }
}
