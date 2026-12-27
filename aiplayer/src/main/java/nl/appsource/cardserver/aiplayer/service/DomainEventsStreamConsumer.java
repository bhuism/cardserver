package nl.appsource.cardserver.aiplayer.service;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.OperationType;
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
public class DomainEventsStreamConsumer {

    private static final long POLL_ERROR_LOG_INTERVAL_MS = 5_000L;

    private final ReactiveStringRedisTemplate redisTemplate;
    private final EventEnvelopeCodec eventEnvelopeCodec;
    private final AiWorker aiWorker;

    private final String consumerName = "aiplayer-" + UUID.randomUUID();
    private final AtomicLong lastPollErrorLogMs = new AtomicLong(0L);
    private volatile Disposable subscription;

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        log.info(
            "Starting DomainEventsStreamConsumer '{}' on stream '{}' (group '{}')",
            consumerName,
            RedisStreams.DOMAIN_EVENTS,
            RedisStreams.AIPLAYER_GROUP
        );
        this.subscription = ensureConsumerGroup()
            .thenMany(Flux.defer(this::pollLoop))
            .subscribe(
                null,
                err -> log.error("DomainEventsStreamConsumer terminated with error", err)
            );
    }

    private Mono<String> ensureConsumerGroup() {
        return redisTemplate.opsForStream()
            .createGroup(RedisStreams.DOMAIN_EVENTS, ReadOffset.latest(), RedisStreams.AIPLAYER_GROUP)
            .doOnSuccess(res -> log.info(
                "Created consumer group '{}' on stream '{}' (result={})",
                RedisStreams.AIPLAYER_GROUP,
                RedisStreams.DOMAIN_EVENTS,
                res
            ))
            .onErrorResume(err -> {
                log.info(
                    "Consumer group '{}' on stream '{}' not created (may already exist or stream not yet created): {}",
                    RedisStreams.AIPLAYER_GROUP,
                    RedisStreams.DOMAIN_EVENTS,
                    err.getMessage()
                );
                return Mono.just("OK");
            });
    }

    @SuppressWarnings("unchecked")
    private Flux<Void> pollLoop() {
        final Consumer consumer = Consumer.from(RedisStreams.AIPLAYER_GROUP, consumerName);
        final StreamReadOptions readOptions = StreamReadOptions.empty().count(50);
        final StreamOffset<String> offset = StreamOffset.create(RedisStreams.DOMAIN_EVENTS, ReadOffset.lastConsumed());

        return Flux.interval(Duration.ZERO, Duration.ofMillis(200))
            .onBackpressureDrop()
            .concatMap(tick -> redisTemplate.opsForStream()
                .read(consumer, readOptions, offset)
                .flatMap(record -> {
                    final MapRecord<String, String, String> mapRecord = (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
                    log.info(
                        "Received record from stream '{}': recordId={}",
                        RedisStreams.DOMAIN_EVENTS,
                        mapRecord.getId()
                    );
                    Mono<Void> action = Mono.empty();
                    try {
                        final EventEnvelope<?> envelope = eventEnvelopeCodec.fromStreamRecord(mapRecord);
                        log.info(
                            "Decoded EventEnvelope from record {}: eventId={}, entityType={}, entityId={}, operation={}, version={}",
                            mapRecord.getId(),
                            envelope.eventId(),
                            envelope.entityType(),
                            envelope.entityId(),
                            envelope.operation(),
                            envelope.version()
                        );
                        if (envelope.entityType() == EntityType.GAME
                            && envelope.operation() == OperationType.UPSERT
                            && envelope.payload() instanceof GameDto gameDto) {
                            action = aiWorker.handleGameUpdate(gameDto);
                        } else {
                            log.info(
                                "Ignoring domain event from record {}: entityType={}, entityId={}, operation={}",
                                mapRecord.getId(),
                                envelope.entityType(),
                                envelope.entityId(),
                                envelope.operation()
                            );
                        }
                    } catch (final RuntimeException ex) {
                        log.error("Failed to process domain event {}", mapRecord.getId(), ex);
                    }
                    return action
                        .onErrorResume(err -> {
                            log.error("AI worker failed for record {}", mapRecord.getId(), err);
                            return Mono.empty();
                        })
                        .then(redisTemplate.opsForStream()
                            .acknowledge(RedisStreams.DOMAIN_EVENTS, RedisStreams.AIPLAYER_GROUP, mapRecord.getId())
                            .doOnSuccess(ackCount -> log.info(
                                "Acknowledged record {} on stream '{}' (group '{}', ackCount={})",
                                mapRecord.getId(),
                                RedisStreams.DOMAIN_EVENTS,
                                RedisStreams.AIPLAYER_GROUP,
                                ackCount
                            )))
                        .then();
                })
                .onErrorResume(err -> {
                    final long now = System.currentTimeMillis();
                    final long prev = lastPollErrorLogMs.get();
                    if (now - prev >= POLL_ERROR_LOG_INTERVAL_MS && lastPollErrorLogMs.compareAndSet(prev, now)) {
                        log.info(
                            "Stream poll error on '{}' (group '{}', will retry): {}",
                            RedisStreams.DOMAIN_EVENTS,
                            RedisStreams.AIPLAYER_GROUP,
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
