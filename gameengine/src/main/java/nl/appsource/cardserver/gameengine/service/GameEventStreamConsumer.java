package nl.appsource.cardserver.gameengine.service;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import nl.appsource.cardserver.events.RedisStreams;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;

@Slf4j
@Service
@Profile("!citest")
@RequiredArgsConstructor
public class GameEventStreamConsumer {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final GameEventCommandCodec commandCodec;
    private final Worker worker;

    private final String consumerName = "gameengine-" + UUID.randomUUID();
    private volatile Disposable subscription;

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        ensureConsumerGroup()
            .thenMany(pollLoop())
            .subscribe(
                null,
                err -> log.error("GameEventStreamConsumer terminated with error", err)
            );
    }

    private Mono<String> ensureConsumerGroup() {
        return redisTemplate.opsForStream()
            .createGroup(RedisStreams.GAME_EVENTS, ReadOffset.latest(), RedisStreams.GAMEENGINE_GROUP)
            .onErrorResume(err -> {
                log.debug("Consumer group {} already exists or stream not yet created: {}", RedisStreams.GAMEENGINE_GROUP, err.getMessage());
                return Mono.just("OK");
            });
    }

    @SuppressWarnings("unchecked")
    private Flux<Void> pollLoop() {
        final Consumer consumer = Consumer.from(RedisStreams.GAMEENGINE_GROUP, consumerName);
        final StreamReadOptions readOptions = StreamReadOptions.empty().count(50);
        final StreamOffset<String> offset = StreamOffset.create(RedisStreams.GAME_EVENTS, ReadOffset.lastConsumed());

        final Flux<Void> loop = Flux.interval(Duration.ZERO, Duration.ofMillis(200))
            .concatMap(tick -> redisTemplate.opsForStream()
                .read(consumer, readOptions, offset)
                .flatMap(record -> {
                    final MapRecord<String, String, String> mapRecord = (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
                    try {
                        final GameEventCommand command = commandCodec.fromStreamRecord(mapRecord);
                        worker.scheduleGameEvent(command);
                    } catch (final RuntimeException ex) {
                        log.error("Failed to decode GameEventCommand {}", mapRecord.getId(), ex);
                    }
                    return redisTemplate.opsForStream()
                        .acknowledge(RedisStreams.GAME_EVENTS, RedisStreams.GAMEENGINE_GROUP, mapRecord.getId())
                        .then();
                })
                .onErrorResume(err -> {
                    log.debug("Stream poll error (will retry): {}", err.getMessage());
                    return Mono.empty();
                }));

        this.subscription = loop.subscribe();
        return Flux.empty();
    }

    @PreDestroy
    public void stop() {
        final Disposable sub = this.subscription;
        if (sub != null && !sub.isDisposed()) {
            sub.dispose();
        }
    }
}
