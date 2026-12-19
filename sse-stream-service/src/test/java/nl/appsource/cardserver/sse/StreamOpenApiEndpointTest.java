package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.security.StatelessResourceServerSecurityConfig;
import nl.appsource.cardserver.webflux.WebFluxCommonConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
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
    private SseStreamProperties properties;

    @MockitoBean
    private Clock clock;

    @MockitoBean
    private ReactiveJwtDecoder reactiveJwtDecoder;

    @Test
    void getStreamOpenApiSpecReturnsYamlWithoutAuthentication() throws IOException {
        final String expectedSpec;
        try (InputStream is = getClass().getResourceAsStream("/static/schema/stream-api.yaml")) {
            assertThat(is).isNotNull();
            expectedSpec = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }

        webTestClient.get()
            .uri("/schema/stream-api.yaml")
            .exchange()
            .expectStatus().isOk()
            .expectBody(String.class)
            .value(body -> {
                assertThat(body).contains("openapi: 3.0.3");
                assertThat(body).isEqualTo(expectedSpec);
            });
    }
}
