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
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Service
@Profile("!citest")
@RequiredArgsConstructor
public class GameEventStreamConsumer {

    private static final long POLL_ERROR_LOG_INTERVAL_MS = 5_000L;

    private final ReactiveStringRedisTemplate redisTemplate;
    private final GameEventCommandCodec commandCodec;
    private final Worker worker;

    private final String consumerName = "gameengine-" + UUID.randomUUID();
    private final AtomicLong lastPollErrorLogMs = new AtomicLong(0L);
    private volatile Disposable subscription;

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        log.info(
            "Starting GameEventStreamConsumer '{}' on stream '{}' (group '{}')",
            consumerName,
            RedisStreams.GAME_EVENTS,
            RedisStreams.GAMEENGINE_GROUP
        );
        this.subscription = ensureConsumerGroup()
            .thenMany(Flux.defer(this::pollLoop))
            .subscribe(
                null,
                err -> log.error("GameEventStreamConsumer terminated with error", err)
            );
    }

    private Mono<String> ensureConsumerGroup() {
        return redisTemplate.opsForStream()
            .createGroup(RedisStreams.GAME_EVENTS, ReadOffset.latest(), RedisStreams.GAMEENGINE_GROUP)
            .doOnSuccess(res -> log.info(
                "Created consumer group '{}' on stream '{}' (result={})",
                RedisStreams.GAMEENGINE_GROUP,
                RedisStreams.GAME_EVENTS,
                res
            ))
            .onErrorResume(err -> {
                log.info(
                    "Consumer group '{}' on stream '{}' not created (may already exist or stream not yet created): {}",
                    RedisStreams.GAMEENGINE_GROUP,
                    RedisStreams.GAME_EVENTS,
                    err.getMessage()
                );
                return Mono.just("OK");
            });
    }

    @SuppressWarnings("unchecked")
    private Flux<Void> pollLoop() {
        final Consumer consumer = Consumer.from(RedisStreams.GAMEENGINE_GROUP, consumerName);
        final StreamReadOptions readOptions = StreamReadOptions.empty().count(50);
        final StreamOffset<String> offset = StreamOffset.create(RedisStreams.GAME_EVENTS, ReadOffset.lastConsumed());

        return Flux.interval(Duration.ZERO, Duration.ofMillis(200))
            .onBackpressureDrop()
            .concatMap(tick -> redisTemplate.opsForStream()
                .read(consumer, readOptions, offset)
                .flatMap(record -> {
                    final MapRecord<String, String, String> mapRecord = (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
                    log.info(
                        "Received record from stream '{}': recordId={}, fields={}",
                        RedisStreams.GAME_EVENTS,
                        mapRecord.getId(),
                        mapRecord.getValue()
                    );
                    try {
                        final GameEventCommand command = commandCodec.fromStreamRecord(mapRecord);
                        log.info(
                            "Decoded GameEventCommand from record {}: uuid={}, gameId={}, userId={}, eventType={}, card={}, say={}, executionTime={}",
                            mapRecord.getId(),
                            command.uuid(),
                            command.gameId(),
                            command.userId(),
                            command.eventType(),
                            command.card(),
                            command.say(),
                            command.executionTime()
                        );
                        worker.scheduleGameEvent(command);
                    } catch (final RuntimeException ex) {
                        log.error("Failed to decode GameEventCommand {}", mapRecord.getId(), ex);
                    }
                    return redisTemplate.opsForStream()
                        .acknowledge(RedisStreams.GAME_EVENTS, RedisStreams.GAMEENGINE_GROUP, mapRecord.getId())
                        .doOnSuccess(ackCount -> log.info(
                            "Acknowledged record {} on stream '{}' (group '{}', ackCount={})",
                            mapRecord.getId(),
                            RedisStreams.GAME_EVENTS,
                            RedisStreams.GAMEENGINE_GROUP,
                            ackCount
                        ))
                        .then();
                })
                .onErrorResume(err -> {
                    final long now = System.currentTimeMillis();
                    final long prev = lastPollErrorLogMs.get();
                    if (now - prev >= POLL_ERROR_LOG_INTERVAL_MS && lastPollErrorLogMs.compareAndSet(prev, now)) {
                        log.info(
                            "Stream poll error on '{}' (group '{}', will retry): {}",
                            RedisStreams.GAME_EVENTS,
                            RedisStreams.GAMEENGINE_GROUP,
                            err.getMessage()
                        );
                    }
                    return Mono.empty();
                }));
    }

    @PreDestroy
    public void stop() {
        final Disposable sub = this.subscription;
        if (sub != null && !sub.isDisposed()) {
            sub.dispose();
        }
    }
}
