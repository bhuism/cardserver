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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Service
@Profile("!citest")
@RequiredArgsConstructor
public class DomainEventsStreamConsumer {

    private static final long POLL_ERROR_LOG_INTERVAL_MS = 5_000L;
    private static final Duration BLOCK_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration ERROR_RETRY_DELAY = Duration.ofMillis(500);
    private static final Duration PEL_RECOVERY_INTERVAL = Duration.ofSeconds(15);
    private static final Duration PEL_MIN_IDLE_TIME = Duration.ofSeconds(30);
    private static final long DLQ_MAX_LEN = 1_000L;
    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(5);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final EventEnvelopeCodec eventEnvelopeCodec;
    private final AiWorker aiWorker;

    private final String consumerName = resolveConsumerName("aiplayer");
    private final AtomicLong lastPollErrorLogMs = new AtomicLong(0L);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Disposable subscription;
    private volatile Disposable pelRecoverySubscription;

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        log.info(
            "Starting DomainEventsStreamConsumer '{}' on stream '{}' (group '{}')",
            consumerName,
            RedisStreams.DOMAIN_EVENTS,
            RedisStreams.AIPLAYER_GROUP
        );
        this.subscription = ensureConsumerGroup()
            .doOnSuccess(ignored -> running.set(true))
            .thenMany(Flux.defer(this::pollLoop))
            .subscribe(
                null,
                err -> {
                    running.set(false);
                    log.error("DomainEventsStreamConsumer terminated with error", err);
                }
            );
        this.pelRecoverySubscription = Flux.interval(PEL_RECOVERY_INTERVAL, PEL_RECOVERY_INTERVAL)
            .onBackpressureDrop()
            .concatMap(tick -> recoverPendingMessages())
            .subscribe(
                null,
                err -> log.error("DomainEventsStreamConsumer PEL recovery terminated with error", err)
            );
    }

    public boolean isRunning() {
        return running.get() && subscription != null && !subscription.isDisposed();
    }

    Mono<String> ensureConsumerGroup() {
        final ReactiveStreamCommands.GroupCommand cmd = ReactiveStreamCommands.GroupCommand
            .createGroup(RedisStreams.AIPLAYER_GROUP)
            .forStream(ByteBuffer.wrap(RedisStreams.DOMAIN_EVENTS.getBytes(StandardCharsets.UTF_8)))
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
                .createGroup(RedisStreams.DOMAIN_EVENTS, ReadOffset.latest(), RedisStreams.AIPLAYER_GROUP);
        return createMono
            .doOnSuccess(res -> log.info(
                "Ensured consumer group '{}' on stream '{}' with MKSTREAM (result={})",
                RedisStreams.AIPLAYER_GROUP,
                RedisStreams.DOMAIN_EVENTS,
                res
            ))
            .onErrorResume(err -> {
                log.info(
                    "Consumer group '{}' on stream '{}' not created (may already exist): {}",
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
        final StreamReadOptions readOptions = StreamReadOptions.empty().count(50).block(BLOCK_TIMEOUT);
        final StreamOffset<String> offset = StreamOffset.create(RedisStreams.DOMAIN_EVENTS, ReadOffset.lastConsumed());
        final Duration readTimeout = BLOCK_TIMEOUT.plus(REDIS_TIMEOUT);

        return Flux.defer(() -> redisTemplate.opsForStream()
            .read(consumer, readOptions, offset)
            .timeout(readTimeout)
            .flatMap(record -> handleRecord((MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record))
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
                final Mono<Void> recovery = isNoGroupError(err) ? ensureConsumerGroup().then() : Mono.empty();
                return recovery.then(Mono.delay(ERROR_RETRY_DELAY)).then();
            }))
            .repeatWhen(completed -> completed
                .takeWhile(ignored -> running.get())
                .delayElements(Duration.ofMillis(10)))
            .subscribeOn(Schedulers.boundedElastic());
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

    @SuppressWarnings("unchecked")
    private Mono<Void> recoverPendingMessages() {
        return redisTemplate.opsForStream()
            .pending(RedisStreams.DOMAIN_EVENTS, RedisStreams.AIPLAYER_GROUP, Range.unbounded(), 25L)
            .timeout(REDIS_TIMEOUT)
            .flatMapMany(pendingMessages -> Flux.fromIterable(pendingMessages))
            .filter(pm -> pm.getElapsedTimeSinceLastDelivery().compareTo(PEL_MIN_IDLE_TIME) >= 0)
            .map(PendingMessage::getId)
            .collectList()
            .filter(ids -> !ids.isEmpty())
            .flatMapMany(ids -> redisTemplate.opsForStream()
                .claim(
                    RedisStreams.DOMAIN_EVENTS,
                    RedisStreams.AIPLAYER_GROUP,
                    consumerName,
                    RedisStreamCommands.XClaimOptions.minIdle(PEL_MIN_IDLE_TIME).ids(ids.toArray(RecordId[]::new))
                )
                .timeout(REDIS_TIMEOUT))
            .flatMap(record -> {
                final MapRecord<String, String, String> mapRecord = (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
                log.warn("Reclaimed orphaned pending record {} from PEL on '{}'", mapRecord.getId(), RedisStreams.DOMAIN_EVENTS);
                return handleRecord(mapRecord);
            })
            .onErrorResume(err -> {
                log.debug("PEL recovery check skipped on '{}': {}", RedisStreams.DOMAIN_EVENTS, err.getMessage());
                return Mono.empty();
            })
            .then();
    }

    private Mono<Void> handleRecord(final MapRecord<String, String, String> mapRecord) {
        log.debug("Received record from stream '{}': recordId={}", RedisStreams.DOMAIN_EVENTS, mapRecord.getId());
        final Mono<Void> action;
        try {
            final EventEnvelope<?> envelope = eventEnvelopeCodec.fromStreamFields(mapRecord.getId().getValue(), mapRecord.getValue());
            if (envelope.entityType() == EntityType.GAME
                && envelope.operation() == OperationType.UPSERT
                && envelope.payload() instanceof GameDto gameDto) {
                action = aiWorker.handleGameUpdate(gameDto);
            } else {
                action = Mono.empty();
            }
        } catch (final RuntimeException ex) {
            log.error("Failed to decode domain event {}; routing to DLQ", mapRecord.getId(), ex);
            return sendToDlq(mapRecord, ex)
                .then(acknowledgeRecord(mapRecord.getId()));
        }
        return action
            .onErrorResume(err -> {
                log.error("AI worker failed for record {}; routing to DLQ", mapRecord.getId(), err);
                return sendToDlq(mapRecord, err);
            })
            .then(acknowledgeRecord(mapRecord.getId()));
    }

    private Mono<Void> sendToDlq(final MapRecord<String, String, String> mapRecord, final Throwable error) {
        final Map<String, String> dlqFields = new LinkedHashMap<>(mapRecord.getValue());
        dlqFields.put(RedisStreams.FIELD_ORIGINAL_RECORD_ID, mapRecord.getId().getValue());
        dlqFields.put(RedisStreams.FIELD_ERROR, error.getClass().getSimpleName() + ": " + error.getMessage());
        return redisTemplate.opsForStream()
            .add(
                StreamRecords.string(dlqFields).withStreamKey(RedisStreams.DOMAIN_EVENTS_AIPLAYER_DLQ),
                RedisStreamCommands.XAddOptions.maxlen(DLQ_MAX_LEN).approximateTrimming(true)
            )
            .timeout(REDIS_TIMEOUT)
            .onErrorResume(dlqErr -> {
                log.error("Failed to publish failed record {} to DLQ '{}'", mapRecord.getId(), RedisStreams.DOMAIN_EVENTS_AIPLAYER_DLQ, dlqErr);
                return Mono.empty();
            })
            .then();
    }

    private Mono<Void> acknowledgeRecord(final RecordId recordId) {
        return redisTemplate.opsForStream()
            .acknowledge(RedisStreams.DOMAIN_EVENTS, RedisStreams.AIPLAYER_GROUP, recordId)
            .timeout(REDIS_TIMEOUT)
            .onErrorResume(err -> {
                log.warn("Failed to acknowledge record {} on '{}'", recordId, RedisStreams.DOMAIN_EVENTS, err);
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
