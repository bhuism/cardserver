package nl.appsource.cardserver.command;

import nl.appsource.cardserver.command.controller.AuthCommandController;
import nl.appsource.cardserver.command.controller.BoomCommandController;
import nl.appsource.cardserver.command.controller.GameCommandController;
import nl.appsource.cardserver.command.controller.UserCommandController;
import nl.appsource.cardserver.command.service.BoomCommandService;
import nl.appsource.cardserver.command.service.GameCommandService;
import nl.appsource.cardserver.command.service.UserCommandService;
import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.CreateInviteRequest;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.GameEventType;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.ScreenOrientation;
import nl.appsource.cardserver.contracts.model.Theme;
import nl.appsource.cardserver.contracts.model.UpdatePreferencesRequest;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.security.StatelessResourceServerSecurityConfig;
import nl.appsource.cardserver.webflux.ForbiddenException;
import nl.appsource.cardserver.webflux.WebFluxCommonConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

@WebFluxTest(controllers = {GameCommandController.class, BoomCommandController.class, AuthCommandController.class, UserCommandController.class})
@Import({StatelessResourceServerSecurityConfig.class, WebFluxCommonConfig.class})
@ActiveProfiles("citest")
class CommandControllersTest {

    @Autowired
    private ApplicationContext applicationContext;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        this.webTestClient = WebTestClient.bindToApplicationContext(applicationContext)
            .apply(springSecurity())
            .configureClient()
            .build();
    }

    @MockitoBean
    private GameCommandService gameCommandService;

    @MockitoBean
    private BoomCommandService boomCommandService;

    @MockitoBean
    private UserCommandService userCommandService;

    @MockitoBean
    private ReactiveJwtDecoder reactiveJwtDecoder;

    @Test
    void submitGameEventReturnsAcceptedForAuthorizedPlayerAndForbiddenForIntruder() {
        final GameEventCommand cmd = new GameEventCommand(UUID.randomUUID(), "game-1", "player-1", GameEventType.PLAY_CARD, Card.Ah, null);

        when(gameCommandService.submitGameEvent(eq("player-1"), eq("game-1"), any(GameEventCommand.class)))
            .thenReturn(Mono.empty());
        when(gameCommandService.submitGameEvent(eq("intruder"), eq("game-1"), any(GameEventCommand.class)))
            .thenReturn(Mono.error(new ForbiddenException("Player is not part of game: game-1")));

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .post()
            .uri("/api/v1/games/game-1/events")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(cmd)
            .exchange()
            .expectStatus().isAccepted();

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("intruder")))
            .post()
            .uri("/api/v1/games/game-1/events")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(cmd)
            .exchange()
            .expectStatus().isForbidden()
            .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody()
            .jsonPath("$.status").isEqualTo(403)
            .jsonPath("$.title").isEqualTo("Forbidden");
    }

    @Test
    void playBoomMapsOptimisticLockingFailureTo409ProblemDetail() {
        when(boomCommandService.playBoom("player-1", "boom-1"))
            .thenReturn(Mono.error(new OptimisticLockingFailureException("CAS mismatch")));

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .post()
            .uri("/api/v1/booms/boom-1/play")
            .exchange()
            .expectStatus().isEqualTo(409)
            .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .expectBody()
            .jsonPath("$.status").isEqualTo(409)
            .jsonPath("$.title").isEqualTo("Conflict");
    }

    @Test
    void loadUserReturnsUpsertedUserDto() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final UserDto user = new UserDto(
            "player-1", 1L, "Alice", "Alice", "alice@example.com", null, "keycloak", "player-1",
            false, GameVariant.ROTTERDAMS, ScreenOrientation.AUTO, Theme.DARK, AiRisc.MEDIUM, false,
            Set.of(), now, now, now
        );
        when(userCommandService.loadUser(any())).thenReturn(Mono.just(user));

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .post()
            .uri("/api/v1/auth/load-user")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.id").isEqualTo("player-1")
            .jsonPath("$.displayName").isEqualTo("Alice");
    }

    @Test
    void userCommandEndpointsAllowSelfAndForbidOtherUserId() {
        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final UserDto user = new UserDto(
            "player-1", 2L, "AliceUpdated", "Alice", "alice@example.com", null, "keycloak", "player-1",
            true, GameVariant.ROTTERDAMS, ScreenOrientation.AUTO, Theme.DARK, AiRisc.MEDIUM, false,
            Set.of("friend-1"), now, now, now
        );
        final UpdatePreferencesRequest prefsReq = new UpdatePreferencesRequest(
            "AliceUpdated", true, GameVariant.ROTTERDAMS, ScreenOrientation.AUTO, Theme.DARK, AiRisc.MEDIUM, false
        );
        when(userCommandService.updatePreferences(eq("player-1"), any(UpdatePreferencesRequest.class))).thenReturn(Mono.just(user));
        when(userCommandService.createInvite(eq("player-1"), any(CreateInviteRequest.class))).thenReturn(Mono.just(user));
        when(userCommandService.deleteInvite("player-1", "friend-1")).thenReturn(Mono.just(user));

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .put()
            .uri("/api/v1/users/player-1/preferences")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(prefsReq)
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.displayName").isEqualTo("AliceUpdated");

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .put()
            .uri("/api/v1/users/other-player/preferences")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(prefsReq)
            .exchange()
            .expectStatus().isForbidden()
            .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .post()
            .uri("/api/v1/users/other-player/invites")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(new CreateInviteRequest("bob"))
            .exchange()
            .expectStatus().isForbidden();

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .delete()
            .uri("/api/v1/users/other-player/invites/friend-1")
            .exchange()
            .expectStatus().isForbidden();
    }

    @Test
    void sendMessageIsServedAtApiV1Messages() {
        final UserMessageDto message = new UserMessageDto("player-1", Set.of("friend-1"), "Hello");
        when(userCommandService.sendMessage(eq("player-1"), any(UserMessageDto.class))).thenReturn(Mono.empty());

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .post()
            .uri("/api/v1/messages")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(message)
            .exchange()
            .expectStatus().isAccepted();

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .post()
            .uri("/api/v1/users/messages")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue(message)
            .exchange()
            .expectStatus().isNotFound();
    }

    @Test
    void getCommandOpenApiSpecReturnsYamlWithoutAuthentication() {
        webTestClient.get()
            .uri("/schema/command-api.yaml")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentType(MediaType.parseMediaType("application/yaml"))
            .expectBody(String.class)
            .value(body -> {
                assertThat(body).contains("operationId: createGame");
                assertThat(body).doesNotContain("operationId: getGames");
            });
    }

    @Test
    void actuatorEndpointsAreDeniedOnBusinessPort() {
        webTestClient.get()
            .uri("/actuator/health")
            .exchange()
            .expectStatus().isUnauthorized();

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .get()
            .uri("/actuator/health")
            .exchange()
            .expectStatus().isForbidden();
    }
}
