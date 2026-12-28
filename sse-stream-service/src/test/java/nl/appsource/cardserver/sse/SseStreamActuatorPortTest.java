package nl.appsource.cardserver.sse;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "management.server.port=0",
        "cardserver.sse.query-service-url=http://cardserver-domain-query-service:8082"
    }
)
@ActiveProfiles("citest")
class SseStreamActuatorPortTest {

    @MockitoBean
    private ReactiveStringRedisTemplate reactiveStringRedisTemplate;

    @MockitoBean
    private ReactiveJwtDecoder reactiveJwtDecoder;

    @Value("${local.server.port}")
    private int businessPort;

    @Value("${local.management.port}")
    private int managementPort;

    @Test
    void servesActuatorProbesOnDedicatedManagementPortAndDeniesOnBusinessPort() {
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
            .uri("/schema/stream-api.yaml")
            .exchange()
            .expectStatus().isOk();
    }
}
