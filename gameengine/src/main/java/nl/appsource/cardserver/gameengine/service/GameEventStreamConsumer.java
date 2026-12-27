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
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Service
@Profile("!citest")
@RequiredArgsConstructor
public class GameEventStreamConsumer {

    private static final long POLL_ERROR_LOG_INTERVAL_MS = 5_000L;
    private static final Duration PEL_RECOVERY_INTERVAL = Duration.ofSeconds(15);
    private static final Duration PEL_MIN_IDLE_TIME = Duration.ofSeconds(30);
    private static final long DLQ_MAX_LEN = 1_000L;
    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(5);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final GameEventCommandCodec commandCodec;
    private final Worker worker;

    private final String consumerName = resolveConsumerName("gameengine");
    private final AtomicLong lastPollErrorLogMs = new AtomicLong(0L);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Disposable subscription;
    private volatile Disposable pelRecoverySubscription;

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        log.info(
            "Starting GameEventStreamConsumer '{}' on stream '{}' (group '{}')",
            consumerName,
            RedisStreams.GAME_EVENTS,
            RedisStreams.GAMEENGINE_GROUP
        );
        this.subscription = ensureConsumerGroup()
            .doOnSuccess(ignored -> running.set(true))
            .thenMany(Flux.defer(this::pollLoop))
            .subscribe(
                null,
                err -> {
                    running.set(false);
                    log.error("GameEventStreamConsumer terminated with error", err);
                }
            );
        this.pelRecoverySubscription = Flux.interval(PEL_RECOVERY_INTERVAL, PEL_RECOVERY_INTERVAL)
            .onBackpressureDrop()
            .concatMap(tick -> recoverPendingMessages())
            .subscribe(
                null,
                err -> log.error("GameEventStreamConsumer PEL recovery terminated with error", err)
            );
    }

    public boolean isRunning() {
        return running.get() && subscription != null && !subscription.isDisposed();
    }

    public int getPendingQueueSize() {
        return worker.getQueueSize();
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
                .flatMap(record -> handleRecord((MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record))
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

    @SuppressWarnings("unchecked")
    private Mono<Void> recoverPendingMessages() {
        return redisTemplate.opsForStream()
            .pending(RedisStreams.GAME_EVENTS, RedisStreams.GAMEENGINE_GROUP, Range.unbounded(), 25L)
            .timeout(REDIS_TIMEOUT)
            .flatMapMany(pendingMessages -> Flux.fromIterable(pendingMessages))
            .filter(pm -> pm.getElapsedTimeSinceLastDelivery().compareTo(PEL_MIN_IDLE_TIME) >= 0)
            .map(PendingMessage::getId)
            .collectList()
            .filter(ids -> !ids.isEmpty())
            .flatMapMany(ids -> redisTemplate.opsForStream()
                .claim(
                    RedisStreams.GAME_EVENTS,
                    RedisStreams.GAMEENGINE_GROUP,
                    consumerName,
                    RedisStreamCommands.XClaimOptions.minIdle(PEL_MIN_IDLE_TIME).ids(ids.toArray(RecordId[]::new))
                )
                .timeout(REDIS_TIMEOUT))
            .flatMap(record -> {
                final MapRecord<String, String, String> mapRecord = (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
                log.warn("Reclaimed orphaned pending record {} from PEL on '{}'", mapRecord.getId(), RedisStreams.GAME_EVENTS);
                return handleRecord(mapRecord);
            })
            .onErrorResume(err -> {
                log.debug("PEL recovery check skipped on '{}': {}", RedisStreams.GAME_EVENTS, err.getMessage());
                return Mono.empty();
            })
            .then();
    }

    private Mono<Void> handleRecord(final MapRecord<String, String, String> mapRecord) {
        log.info(
            "Received record from stream '{}': recordId={}",
            RedisStreams.GAME_EVENTS,
            mapRecord.getId()
        );
        try {
            final GameEventCommand command = commandCodec.fromStreamFields(mapRecord.getValue());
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
            worker.scheduleGameEvent(command, () -> acknowledgeAsync(mapRecord.getId()));
            return Mono.empty();
        } catch (final RuntimeException ex) {
            log.error("Failed to decode GameEventCommand {}; routing to DLQ", mapRecord.getId(), ex);
            return sendToDlq(mapRecord, ex)
                .then(acknowledgeRecord(mapRecord.getId()));
        }
    }

    private Mono<Void> sendToDlq(final MapRecord<String, String, String> mapRecord, final Throwable error) {
        final Map<String, String> dlqFields = new LinkedHashMap<>(mapRecord.getValue());
        dlqFields.put(RedisStreams.FIELD_ORIGINAL_RECORD_ID, mapRecord.getId().getValue());
        dlqFields.put(RedisStreams.FIELD_ERROR, error.getClass().getSimpleName() + ": " + error.getMessage());
        return redisTemplate.opsForStream()
            .add(
                StreamRecords.string(dlqFields).withStreamKey(RedisStreams.GAME_EVENTS_DLQ),
                RedisStreamCommands.XAddOptions.maxlen(DLQ_MAX_LEN).approximateTrimming(true)
            )
            .timeout(REDIS_TIMEOUT)
            .onErrorResume(dlqErr -> {
                log.error("Failed to publish poison-pill record {} to DLQ '{}'", mapRecord.getId(), RedisStreams.GAME_EVENTS_DLQ, dlqErr);
                return Mono.empty();
            })
            .then();
    }

    private Mono<Void> acknowledgeRecord(final RecordId recordId) {
        return redisTemplate.opsForStream()
            .acknowledge(RedisStreams.GAME_EVENTS, RedisStreams.GAMEENGINE_GROUP, recordId)
            .timeout(REDIS_TIMEOUT)
            .doOnSuccess(ackCount -> log.info(
                "Acknowledged record {} on stream '{}' (group '{}', ackCount={})",
                recordId,
                RedisStreams.GAME_EVENTS,
                RedisStreams.GAMEENGINE_GROUP,
                ackCount
            ))
            .onErrorResume(err -> {
                log.warn("Failed to acknowledge record {} on '{}'", recordId, RedisStreams.GAME_EVENTS, err);
                return Mono.empty();
            })
            .then();
    }

    private void acknowledgeAsync(final RecordId recordId) {
        acknowledgeRecord(recordId).subscribe();
    }

    private static String resolveConsumerName(final String prefix) {
        final String hostname = System.getenv("HOSTNAME");
        if (hostname != null && !hostname.isBlank()) {
            return prefix + "-" + hostname;
        }
        return prefix + "-local";
    }

    @PreDestroy
    public void stop() {
        running.set(false);
        final Disposable pelSub = this.pelRecoverySubscription;
        if (pelSub != null && !pelSub.isDisposed()) {
            pelSub.dispose();
        }
        final Disposable sub = this.subscription;
        if (sub != null && !sub.isDisposed()) {
            sub.dispose();
        }
    }
}
