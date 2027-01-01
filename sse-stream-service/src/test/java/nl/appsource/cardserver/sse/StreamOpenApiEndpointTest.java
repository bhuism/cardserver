package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.security.StatelessResourceServerSecurityConfig;
import nl.appsource.cardserver.webflux.WebFluxCommonConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

@WebFluxTest(controllers = SseStreamController.class)
@Import({StatelessResourceServerSecurityConfig.class, WebFluxCommonConfig.class})
@ActiveProfiles("citest")
class StreamOpenApiEndpointTest {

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
    private StreamEventSource streamEventSource;

    @MockitoBean
    private SseEventFilterAndSanitizer sanitizer;

    @MockitoBean
    private SseSessionStore sseSessionStore;

    @MockitoBean
    private PresenceEventPublisher presenceEventPublisher;

    @MockitoBean
    private SseStreamProperties properties;

    @MockitoBean
    private Clock clock;

    @MockitoBean
    private ReactiveJwtDecoder reactiveJwtDecoder;

    @Test
    void getStreamOpenApiSpecReturnsYamlWithoutAuthentication() {
        webTestClient.get()
            .uri("/schema/stream-api.yaml")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentType(MediaType.parseMediaType("application/yaml"))
            .expectBody(String.class)
            .value(body -> {
                assertThat(body).contains("operationId: streamEvents");
                assertThat(body).contains("operationId: getSseSessions");
                assertThat(body).contains("X-SSE-Session-Id");
                assertThat(body).contains("SseEvent:");
                assertThat(body).contains("SseEventType:");
                assertThat(body).doesNotContain("operationId: createGame");
            });
    }

    @Test
    void getSseSessionsRequiresAuthentication() {
        webTestClient.get()
            .uri("/api/v1/stream/sessions")
            .exchange()
            .expectStatus().isUnauthorized();
    }

    @Test
    void getSseSessionsReturnsRedisSessionsForAdminAndForbidsNonAdmin() {
        final Instant connected = Instant.parse("2026-01-01T12:00:00Z");
        final Instant activity = Instant.parse("2026-01-01T12:01:00Z");
        final Instant expires = Instant.parse("2026-01-01T13:00:00Z");
        when(sseSessionStore.findAll()).thenReturn(Flux.just(
            new SseSession(
                "sess-1",
                "player-1",
                "sub-1",
                "pod-1",
                "100-0",
                connected,
                activity,
                expires,
                SseSessionStatus.ACTIVE
            )
        ));

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("player-1")))
            .get()
            .uri("/api/v1/stream/sessions")
            .exchange()
            .expectStatus().isForbidden()
            .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("YqI3QttWmwRKgyTIX9Idok1admqp")))
            .get()
            .uri("/api/v1/stream/sessions")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
            .expectBody()
            .jsonPath("$[0].sessionId").isEqualTo("sess-1")
            .jsonPath("$[0].playerId").isEqualTo("player-1")
            .jsonPath("$[0].nodeId").isEqualTo("pod-1")
            .jsonPath("$[0].lastEventId").isEqualTo("100-0")
            .jsonPath("$[0].status").isEqualTo("ACTIVE");
    }

    @Test
    void actuatorEndpointsAreDeniedOnBusinessPort() {
        webTestClient.get()
            .uri("/actuator/health")
            .exchange()
            .expectStatus().isUnauthorized();

        webTestClient.mutateWith(mockJwt())
            .get()
            .uri("/actuator/health")
            .exchange()
            .expectStatus().isForbidden();
    }
}
