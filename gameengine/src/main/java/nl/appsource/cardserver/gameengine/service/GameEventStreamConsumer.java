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
import org.springframework.data.redis.connection.ReactiveStreamCommands;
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
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Service
@Profile("!citest")
@RequiredArgsConstructor
public class GameEventStreamConsumer {

    private static final long POLL_ERROR_LOG_INTERVAL_MS = 5_000L;
    private static final Duration BLOCK_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration ERROR_RETRY_DELAY = Duration.ofMillis(500);
    private static final Duration PEL_RECOVERY_INTERVAL = Duration.ofSeconds(15);
    private static final Duration PEL_MIN_IDLE_TIME = Duration.ofSeconds(30);
    private static final long MAX_DELIVERY_ATTEMPTS = 5L;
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

    Mono<String> ensureConsumerGroup() {
        final ReactiveStreamCommands.GroupCommand cmd = ReactiveStreamCommands.GroupCommand
            .createGroup(RedisStreams.GAMEENGINE_GROUP)
            .forStream(ByteBuffer.wrap(RedisStreams.GAME_EVENTS.getBytes(StandardCharsets.UTF_8)))
            .at(ReadOffset.latest())
            .makeStream(true);
        final Flux<org.springframework.data.redis.connection.ReactiveRedisConnection.CommandResponse<ReactiveStreamCommands.GroupCommand, String>> execFlux =
            redisTemplate.execute(connection -> connection.streamCommands().xGroup(Mono.just(cmd)));
        final Mono<String> createMono = execFlux != null
            ? execFlux.next()
                .timeout(REDIS_TIMEOUT)
                .map(response -> response.getOutput() != null ? response.getOutput() : "OK")
                .defaultIfEmpty("OK")
            : redisTemplate.opsForStream()
                .createGroup(RedisStreams.GAME_EVENTS, ReadOffset.latest(), RedisStreams.GAMEENGINE_GROUP);
        return createMono
            .doOnSuccess(res -> log.info(
                "Ensured consumer group '{}' on stream '{}' with MKSTREAM (result={})",
                RedisStreams.GAMEENGINE_GROUP,
                RedisStreams.GAME_EVENTS,
                res
            ))
            .onErrorResume(err -> {
                log.info(
                    "Consumer group '{}' on stream '{}' not created (may already exist): {}",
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
        final StreamReadOptions readOptions = StreamReadOptions.empty().count(50).block(BLOCK_TIMEOUT);
        final StreamOffset<String> offset = StreamOffset.create(RedisStreams.GAME_EVENTS, ReadOffset.lastConsumed());
        final Duration readTimeout = BLOCK_TIMEOUT.plus(REDIS_TIMEOUT);

        return Flux.defer(() -> redisTemplate.opsForStream()
            .read(consumer, readOptions, offset)
            .timeout(readTimeout)
            .flatMap(record -> handleRecord((MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record, 1L))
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
                final Mono<Void> recovery = isNoGroupError(err) ? ensureConsumerGroup().then() : Mono.empty();
                return recovery.then(Mono.delay(ERROR_RETRY_DELAY)).then();
            }))
            .repeatWhen(completed -> completed
                .takeWhile(ignored -> running.get())
                .delayElements(Duration.ofMillis(10)))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @SuppressWarnings("unchecked")
    private Mono<Void> recoverPendingMessages() {
        return redisTemplate.opsForStream()
            .pending(RedisStreams.GAME_EVENTS, RedisStreams.GAMEENGINE_GROUP, Range.unbounded(), 25L)
            .timeout(REDIS_TIMEOUT)
            .flatMapMany(pendingMessages -> Flux.fromIterable(pendingMessages))
            .filter(pm -> pm.getElapsedTimeSinceLastDelivery().compareTo(PEL_MIN_IDLE_TIME) >= 0)
            .collectMap(PendingMessage::getId, PendingMessage::getTotalDeliveryCount)
            .filter(deliveryCounts -> !deliveryCounts.isEmpty())
            .flatMapMany(deliveryCounts -> redisTemplate.opsForStream()
                .claim(
                    RedisStreams.GAME_EVENTS,
                    RedisStreams.GAMEENGINE_GROUP,
                    consumerName,
                    RedisStreamCommands.XClaimOptions.minIdle(PEL_MIN_IDLE_TIME)
                        .ids(deliveryCounts.keySet().toArray(RecordId[]::new))
                )
                .timeout(REDIS_TIMEOUT)
                .flatMap(record -> {
                    final MapRecord<String, String, String> mapRecord = (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
                    final long attempts = deliveryCounts.getOrDefault(mapRecord.getId(), 1L) + 1L;
                    log.warn(
                        "Reclaimed orphaned pending record {} from PEL on '{}' (attempt {})",
                        mapRecord.getId(),
                        RedisStreams.GAME_EVENTS,
                        attempts
                    );
                    return handleRecord(mapRecord, attempts);
                }))
            .onErrorResume(err -> {
                log.debug("PEL recovery check skipped on '{}': {}", RedisStreams.GAME_EVENTS, err.getMessage());
                return Mono.empty();
            })
            .then();
    }

    Mono<Void> handleRecord(final MapRecord<String, String, String> mapRecord, final long deliveryAttempt) {
        log.info(
            "Received record from stream '{}': recordId={}, attempt={}",
            RedisStreams.GAME_EVENTS,
            mapRecord.getId(),
            deliveryAttempt
        );
        final GameEventCommand command;
        try {
            command = commandCodec.fromStreamFields(mapRecord.getValue());
            log.info(
                "Decoded GameEventCommand from record {}: uuid={}, gameId={}, userId={}, eventType={}, card={}, say={}",
                mapRecord.getId(),
                command.uuid(),
                command.gameId(),
                command.userId(),
                command.eventType(),
                command.card(),
                command.say()
            );
        } catch (final RuntimeException ex) {
            log.error("Failed to decode GameEventCommand {}; routing to DLQ", mapRecord.getId(), ex);
            return sendToDlq(mapRecord, ex)
                .then(acknowledgeRecord(mapRecord.getId()));
        }
        return worker.executeGameEvent(command)
            .then(Mono.defer(() -> acknowledgeRecord(mapRecord.getId())))
            .onErrorResume(err -> {
                if (isRetryableError(err) && deliveryAttempt < MAX_DELIVERY_ATTEMPTS) {
                    log.warn(
                        "Transient failure executing GameEventCommand {} (record {}, attempt {}/{}); leaving pending for PEL retry",
                        command.uuid(),
                        mapRecord.getId(),
                        deliveryAttempt,
                        MAX_DELIVERY_ATTEMPTS,
                        err
                    );
                    return Mono.empty();
                }
                log.error(
                    "Unrecoverable failure executing GameEventCommand {} (record {}, attempt {}); routing to DLQ",
                    command.uuid(),
                    mapRecord.getId(),
                    deliveryAttempt,
                    err
                );
                return sendToDlq(mapRecord, err)
                    .then(Mono.defer(() -> acknowledgeRecord(mapRecord.getId())));
            });
    }

    private static boolean isRetryableError(final Throwable err) {
        Throwable cursor = Exceptions.unwrap(err);
        while (cursor != null) {
            if (WorkerImpl.isTransientLockError(cursor) || cursor instanceof TimeoutException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static boolean isNoGroupError(final Throwable err) {
        Throwable cursor = err;
        while (cursor != null) {
            final String msg = cursor.getMessage();
            if (msg != null && msg.contains("NOGROUP")) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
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
