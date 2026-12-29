package nl.appsource.cardserver.query.controller;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

@WebFluxTest(controllers = {RootController.class, VersionController.class})
@Import({StatelessResourceServerSecurityConfig.class, WebFluxCommonConfig.class})
@ActiveProfiles("citest")
class RootControllerTest {

    @Autowired
    private ApplicationContext applicationContext;

    private WebTestClient webTestClient;

    @MockitoBean
    private ReactiveJwtDecoder reactiveJwtDecoder;

    @BeforeEach
    void setUp() {
        this.webTestClient = WebTestClient.bindToApplicationContext(applicationContext)
            .apply(springSecurity())
            .configureClient()
            .build();
    }

    @Test
    void getRootReturnsHtmlPageWithAllOpenApiSpecsAndReactCodegenCommands() {
        webTestClient.get()
            .uri("/")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
            .expectBody(String.class)
            .value(body -> {
                assertThat(body).contains("Klaverjas Cardserver");
                assertThat(body).contains("Cardserver API Specifications");
                assertThat(body).contains("/schema/query-api.yaml");
                assertThat(body).contains("/schema/command-api.yaml");
                assertThat(body).contains("/schema/stream-api.yaml");
                assertThat(body).contains("id=\"yaml-viewer-dialog\"");
                assertThat(body).contains("viewSpec('/schema/query-api.yaml'");
                assertThat(body).contains("viewSpec('/schema/command-api.yaml'");
                assertThat(body).contains("viewSpec('/schema/stream-api.yaml'");
                assertThat(body).doesNotContain("target=\"_blank\">View</a>");
                assertThat(body).doesNotContain("/actuator/health");
                assertThat(body).contains("Generate React Clients");
                assertThat(body).contains("npx @openapitools/openapi-generator-cli");
                assertThat(body).contains("openapi-typescript");
                assertThat(body).contains("orval");
                assertThat(body).contains("RTK Query");
                assertThat(body).contains("https://api.klaversjassen.nl/schema/query-api.yaml");
                assertThat(body).contains("https://api.klaversjassen.nl/schema/command-api.yaml");
                assertThat(body).contains("https://api.klaversjassen.nl/schema/stream-api.yaml");
                assertThat(body).contains("--endpointPrefix command");
                assertThat(body).contains("--endpointPrefix stream");
                assertThat(body).contains("GameQueryApi");
                assertThat(body).contains("GameCommandApi");
                assertThat(body).contains("AuthCommandApi");
                assertThat(body).contains("SseStreamApi");
            });
    }

    @Test
    void getIndexHtmlReturnsSameHtmlPage() {
        webTestClient.get()
            .uri("/index.html")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
            .expectBody(String.class)
            .value(body -> assertThat(body).contains("Klaverjas Cardserver"));
    }

    @Test
    void getVersionJsonReturnsServiceVersion() {
        webTestClient.get()
            .uri("/version.json")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().value("CardServerVersion", value -> assertThat(value).matches("[0-9a-f]{7,40}"))
            .expectBody()
            .jsonPath("$.service").isEqualTo("domain-query-service")
            .jsonPath("$.gitHash").value(value -> assertThat(value.toString()).matches("[0-9a-f]{7,40}"))
            .jsonPath("$.gitShortHash").value(value -> assertThat(value.toString()).matches("[0-9a-f]{7,40}"))
            .jsonPath("$.gitBranch").isNotEmpty()
            .jsonPath("$.javaVersion").isNotEmpty()
            .jsonPath("$.springBootVersion").isNotEmpty()
            .jsonPath("$.startedAt").isNotEmpty()
            .jsonPath("$.uptimeSeconds").doesNotExist()
            .jsonPath("$.timestamp").isNotEmpty()
            .jsonPath("$.availableProcessors").value(value -> assertThat(Integer.parseInt(value.toString())).isPositive())
            .jsonPath("$.activeThreads").value(value -> assertThat(Integer.parseInt(value.toString())).isPositive())
            .jsonPath("$.memoryUsedBytes").value(value -> assertThat(Long.parseLong(value.toString())).isGreaterThanOrEqualTo(0L))
            .jsonPath("$.memoryTotalBytes").value(value -> assertThat(Long.parseLong(value.toString())).isPositive())
            .jsonPath("$.memoryMaxBytes").value(value -> assertThat(Long.parseLong(value.toString())).isPositive());
    }

    @Test
    void getQueryOpenApiSpecIsPubliclyAccessible() {
        webTestClient.get()
            .uri("/schema/query-api.yaml")
            .exchange()
            .expectStatus().isOk()
            .expectBody(String.class)
            .value(body -> assertThat(body).contains("openapi: 3.0.3"));
    }

    @Test
    void getLogoIsPubliclyAccessible() {
        webTestClient.get()
            .uri("/logo192.png")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentType(MediaType.IMAGE_PNG)
            .expectBody()
            .consumeWith(result -> assertThat(result.getResponseBody()).isNotNull().isNotEmpty());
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
