package nl.appsource.cardserver.command;

import nl.appsource.cardserver.documents.repository.BoomRepository;
import nl.appsource.cardserver.documents.repository.FeedbackRepository;
import nl.appsource.cardserver.documents.repository.GameRepository;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.security.CouchbasePlayerIdResolver;
import nl.appsource.cardserver.security.PlayerIdResolver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "management.server.port=0"
    }
)
@ActiveProfiles("citest")
class DomainCommandActuatorPortTest {

    @MockitoBean
    private BoomRepository boomRepository;

    @MockitoBean
    private FeedbackRepository feedbackRepository;

    @MockitoBean
    private GameRepository gameRepository;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private ReactiveJwtDecoder reactiveJwtDecoder;

    @Autowired
    private PlayerIdResolver playerIdResolver;

    @Value("${local.server.port}")
    private int businessPort;

    @Value("${local.management.port}")
    private int managementPort;

    @Test
    void servesActuatorProbesOnDedicatedManagementPortAndDeniesOnBusinessPort() {
        assertThat(playerIdResolver).isInstanceOf(CouchbasePlayerIdResolver.class);
        assertThat(managementPort).isPositive().isNotEqualTo(businessPort);

        final WebTestClient managementClient = WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + managementPort)
            .build();
        managementClient.get()
            .uri("/actuator/health/liveness")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.status").isEqualTo("UP");
        managementClient.get()
            .uri("/actuator/health/readiness")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.status").isEqualTo("UP");

        final WebTestClient businessClient = WebTestClient.bindToServer()
            .baseUrl("http://localhost:" + businessPort)
            .build();
        businessClient.get()
            .uri("/actuator/health")
            .exchange()
            .expectStatus().isUnauthorized();
        businessClient.get()
            .uri("/schema/command-api.yaml")
            .exchange()
            .expectStatus().isOk();
    }
}
