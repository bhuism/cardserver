package nl.appsource.cardserver.gameengine.service;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.openapi.config.RedisTopics;
import nl.appsource.generated.openapi.model.GameEvent;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.stream.StreamReceiver;
import org.springframework.stereotype.Service;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;
import tools.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

@Slf4j
@Service
@Profile({"development", "production"})
@RequiredArgsConstructor
public class RedisEventListenerImpl {

    private static final String GROUP_NAME = "gameEngine-worker";
    private static final String CONSUMER_NAME = "worker-" + UUID.randomUUID();

    private final JsonMapper jsonMapper;
    private final Worker worker;
    private final ReactiveStringRedisTemplate reactiveStringRedisTemplate;
    private final StreamReceiver<String, MapRecord<String, String, String>> streamReceiver;

    private Disposable subscription;

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        log.info("Starting Redis stream listener on {} with group {}", RedisTopics.GAME_EVENTS_TOPIC, GROUP_NAME);
        final byte[] streamBytes = RedisTopics.GAME_EVENTS_TOPIC.getBytes(StandardCharsets.UTF_8);

        subscription = reactiveStringRedisTemplate.execute(conn ->
            conn.streamCommands().xGroupCreate(
                ByteBuffer.wrap(streamBytes),
                GROUP_NAME,
                ReadOffset.latest(),
                true
            )
        )
        .onErrorResume(e -> Mono.empty())
        .thenMany(streamReceiver.receiveAutoAck(
            Consumer.from(GROUP_NAME, CONSUMER_NAME),
            StreamOffset.create(RedisTopics.GAME_EVENTS_TOPIC, ReadOffset.lastConsumed())
        ))
        .retryWhen(Retry.backoff(Long.MAX_VALUE, Duration.ofSeconds(2)).maxBackoff(Duration.ofSeconds(10)))
        .subscribe(
            record -> {
                final String payload = record.getValue().get("payload");
                if (payload != null) {
                    try {
                        final GameEvent gameEvent = jsonMapper.readValue(payload, GameEvent.class);
                        worker.scheduleGameEvent(gameEvent);
                    } catch (final Exception e) {
                        log.error("Error processing Redis stream event: payload={}", payload, e);
                    }
                }
            },
            error -> log.error("Error in Redis stream receiver for {}", RedisTopics.GAME_EVENTS_TOPIC, error)
        );
    }

    @PreDestroy
    public void cleanup() {
        if (subscription != null && !subscription.isDisposed()) {
            subscription.dispose();
        }
    }

}
