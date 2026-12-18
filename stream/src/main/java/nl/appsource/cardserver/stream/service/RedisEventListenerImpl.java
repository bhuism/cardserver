package nl.appsource.cardserver.stream.service;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.openapi.MyServerSentEvent;
import nl.appsource.cardserver.openapi.config.RedisTopics;
import org.reactivestreams.Publisher;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.ReactiveSubscription;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.stereotype.Service;
import reactor.core.Disposable;
import reactor.core.publisher.Sinks;
import reactor.util.retry.Retry;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

@Slf4j
@Service
@Profile({"development", "production"})
@RequiredArgsConstructor
public class RedisEventListenerImpl implements RedisEventListener, KafkaEventListener {

    private final JsonMapper jsonMapper;

    private final ReactiveStringRedisTemplate reactiveStringRedisTemplate;

    private final Sinks.Many<MyServerSentEvent<?>> sseChannel = Sinks.many()
        .multicast()
        .directBestEffort();

    private Disposable subscription;

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        log.info("Subscribing to Redis channel: {}", RedisTopics.SSE_TOPIC);
        subscription = reactiveStringRedisTemplate.listenTo(ChannelTopic.of(RedisTopics.SSE_TOPIC))
            .map(ReactiveSubscription.Message::getMessage)
            .retryWhen(Retry.backoff(Long.MAX_VALUE, Duration.ofSeconds(2)).maxBackoff(Duration.ofSeconds(10)))
            .subscribe(
                documentPayload -> {
                    try {
                        final MyServerSentEvent<?> myServerSentEvent = jsonMapper.readValue(documentPayload, MyServerSentEvent.class);
                        sseChannel.emitNext(myServerSentEvent, Sinks.EmitFailureHandler.busyLooping(Duration.ofSeconds(1)));
                    } catch (final Exception e) {
                        log.error("Error processing Redis SSE event: document={}", documentPayload, e);
                    }
                },
                error -> log.error("Error in Redis SSE subscription", error)
            );
    }

    @PreDestroy
    public void cleanup() {
        if (subscription != null && !subscription.isDisposed()) {
            subscription.dispose();
        }
    }

    @Override
    public Publisher<MyServerSentEvent<?>> redisStreams() {
        return sseChannel.asFlux();
    }

}
