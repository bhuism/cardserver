package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.security.PlayerIdResolver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
    "cardserver.sse.query-service-url=http://cardserver-domain-query-service:8082"
})
@ActiveProfiles("citest")
class SseStreamApplicationContextTest {

    @MockitoBean
    private ReactiveStringRedisTemplate reactiveStringRedisTemplate;

    @MockitoBean
    private ReactiveJwtDecoder reactiveJwtDecoder;

    @Autowired
    private PlayerIdResolver playerIdResolver;

    @Autowired
    private SseSessionStore sseSessionStore;

    @Autowired
    private PresenceEventPublisher presenceEventPublisher;

    @Value("${server.port}")
    private int serverPort;

    @Value("${management.server.port}")
    private int managementServerPort;

    @Test
    void contextLoadsAndWiresRedisPlayerIdResolverWithoutWebClientBuilderBean() {
        assertThat(playerIdResolver).isInstanceOf(RedisPlayerIdResolver.class);
        assertThat(sseSessionStore).isInstanceOf(RedisSseSessionStore.class);
        assertThat(presenceEventPublisher).isInstanceOf(RedisPresenceEventPublisher.class);
        assertThat(serverPort).isEqualTo(8083);
        assertThat(managementServerPort).isEqualTo(9083);
    }
}
