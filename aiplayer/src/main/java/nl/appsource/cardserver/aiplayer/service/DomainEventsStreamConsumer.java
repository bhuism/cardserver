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

@Slf4j
@Service
@Profile("!citest")
@RequiredArgsConstructor
public class DomainEventsStreamConsumer {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final EventEnvelopeCodec eventEnvelopeCodec;
    private final AiWorker aiWorker;

    private final String consumerName = "aiplayer-" + UUID.randomUUID();
    private volatile Disposable subscription;

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        ensureConsumerGroup()
            .thenMany(pollLoop())
            .subscribe(
                null,
                err -> log.error("DomainEventsStreamConsumer terminated with error", err)
            );
    }

    private Mono<String> ensureConsumerGroup() {
        return redisTemplate.opsForStream()
            .createGroup(RedisStreams.DOMAIN_EVENTS, ReadOffset.latest(), RedisStreams.AIPLAYER_GROUP)
            .onErrorResume(err -> {
                log.debug("Consumer group {} already exists: {}", RedisStreams.AIPLAYER_GROUP, err.getMessage());
                return Mono.just("OK");
            });
    }

    @SuppressWarnings("unchecked")
    private Flux<Void> pollLoop() {
        final Consumer consumer = Consumer.from(RedisStreams.AIPLAYER_GROUP, consumerName);
        final StreamReadOptions readOptions = StreamReadOptions.empty().count(50);
        final StreamOffset<String> offset = StreamOffset.create(RedisStreams.DOMAIN_EVENTS, ReadOffset.lastConsumed());

        final Flux<Void> loop = Flux.interval(Duration.ZERO, Duration.ofMillis(200))
            .concatMap(tick -> redisTemplate.opsForStream()
                .read(consumer, readOptions, offset)
                .flatMap(record -> {
                    final MapRecord<String, String, String> mapRecord = (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
                    Mono<Void> action = Mono.empty();
                    try {
                        final EventEnvelope<?> envelope = eventEnvelopeCodec.fromStreamRecord(mapRecord);
                        if (envelope.entityType() == EntityType.GAME
                            && envelope.operation() == OperationType.UPSERT
                            && envelope.payload() instanceof GameDto gameDto) {
                            action = aiWorker.handleGameUpdate(gameDto);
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
                            .acknowledge(RedisStreams.DOMAIN_EVENTS, RedisStreams.AIPLAYER_GROUP, mapRecord.getId()))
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
