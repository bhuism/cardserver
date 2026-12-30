package nl.appsource.cardserver.sse;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.Limit;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
public class RedisStreamTailer implements StreamEventSource {

    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(5);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final EventEnvelopeCodec envelopeCodec;
    private final SseStreamProperties properties;

    private final Sinks.Many<EventEnvelope<?>> liveSink = Sinks.many().multicast().directBestEffort();
    private final AtomicBoolean tailerStarted = new AtomicBoolean(false);
    private final AtomicReference<String> sharedCursor = new AtomicReference<>("0-0");
    private volatile Disposable tailerSubscription;

    public RedisStreamTailer(
        final ReactiveStringRedisTemplate redisTemplate,
        final EventEnvelopeCodec envelopeCodec,
        final SseStreamProperties properties
    ) {
        this.redisTemplate = redisTemplate;
        this.envelopeCodec = envelopeCodec;
        this.properties = properties;
    }

    @Override
    public Flux<EventEnvelope<?>> streamEvents(final String lastEventId) {
        log.info("Subscribing SSE client to shared RedisStreamTailer on stream '{}' from lastEventId={}", properties.getStreamKey(), lastEventId);
        ensureSharedTailerStarted();

        if (lastEventId == null || lastEventId.isBlank()) {
            return liveSink.asFlux();
        }

        if (!isValidStreamId(lastEventId)) {
            log.warn("Malformed Last-Event-ID '{}' received; emitting RESYNC", lastEventId);
            return resolveLatestStreamId()
                .flatMapMany(latestId -> Flux.concat(
                    Mono.just(EventEnvelope.resync(latestId, "invalid-last-event-id")),
                    liveSink.asFlux()
                ));
        }

        return resolveEarliestStreamId()
            .flatMapMany(earliestId -> {
                if (isEvicted(lastEventId, earliestId)) {
                    return resolveLatestStreamId()
                        .flatMapMany(latestId -> Flux.concat(
                            Mono.just(EventEnvelope.resync(latestId, "evicted-last-event-id")),
                            liveSink.asFlux()
                        ));
                }
                return catchUpThenJoinLive(lastEventId);
            })
            .switchIfEmpty(Flux.defer(liveSink::asFlux));
    }

    private void ensureSharedTailerStarted() {
        if (tailerStarted.compareAndSet(false, true)) {
            this.tailerSubscription = resolveLatestStreamId()
                .doOnNext(sharedCursor::set)
                .thenMany(Flux.defer(this::sharedPollLoop))
                .subscribe(
                    envelope -> liveSink.tryEmitNext(envelope),
                    err -> {
                        log.error("Shared RedisStreamTailer terminated unexpectedly", err);
                        tailerStarted.set(false);
                    }
                );
        }
    }

    @SuppressWarnings("unchecked")
    private Flux<EventEnvelope<?>> sharedPollLoop() {
        final Duration blockTimeout = properties.getBlockTimeout();
        final Duration readTimeout = blockTimeout.plus(REDIS_TIMEOUT);
        log.info("Starting single shared Redis stream tailer on '{}' from offset {} (block={}ms)",
            properties.getStreamKey(), sharedCursor.get(), blockTimeout.toMillis());
        return Flux.<EventEnvelope<?>>defer(() -> {
            final StreamOffset<String> offset = StreamOffset.create(
                properties.getStreamKey(),
                ReadOffset.from(sharedCursor.get())
            );
            final StreamReadOptions options = StreamReadOptions.empty()
                .count(properties.getBatchSize())
                .block(blockTimeout);

            return redisTemplate.opsForStream()
                .read(options, offset)
                .timeout(readTimeout)
                .<EventEnvelope<?>>mapNotNull(record -> {
                    final MapRecord<String, String, String> mapRecord = (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
                    sharedCursor.set(mapRecord.getId().getValue());
                    try {
                        return envelopeCodec.fromStreamFields(mapRecord.getId().getValue(), mapRecord.getValue());
                    } catch (final RuntimeException ex) {
                        log.error("Failed to decode domain event record {} on '{}'", mapRecord.getId(), properties.getStreamKey(), ex);
                        return null;
                    }
                })
                .onErrorResume(err -> {
                    log.warn("Shared RedisStreamTailer poll error on '{}' (will retry): {}", properties.getStreamKey(), err.getMessage());
                    return Mono.delay(properties.getPollInterval()).thenMany(Flux.empty());
                });
        }).repeatWhen(completed -> completed
            .takeWhile(ignored -> tailerStarted.get())
            .delayElements(Duration.ofMillis(10)))
            .subscribeOn(Schedulers.boundedElastic());
    }

    @SuppressWarnings("unchecked")
    Flux<EventEnvelope<?>> catchUpThenJoinLive(final String lastEventId) {
        return Flux.defer(() -> {
            final AtomicReference<String> replayCursor = new AtomicReference<>(lastEventId);
            final Sinks.Many<EventEnvelope<?>> liveBuffer = Sinks.many().unicast().onBackpressureBuffer();
            final Disposable liveForwarder = liveSink.asFlux().subscribe(
                envelope -> liveBuffer.tryEmitNext(envelope),
                liveBuffer::tryEmitError,
                liveBuffer::tryEmitComplete
            );

            final StreamReadOptions options = StreamReadOptions.empty().count(properties.getBatchSize());
            final Flux<EventEnvelope<?>> catchUp = Flux.defer(() -> readCatchUpBatch(replayCursor, options))
                .expand(batch -> batch.size() >= properties.getBatchSize()
                    ? readCatchUpBatch(replayCursor, options)
                    : Mono.empty())
                .flatMapIterable(batch -> batch);

            final Flux<EventEnvelope<?>> live = liveBuffer.asFlux()
                .filter(envelope -> envelope.eventId() == null || isStrictlyAfter(envelope.eventId(), replayCursor.get()));

            return Flux.concat(catchUp, live)
                .doFinally(signal -> {
                    if (!liveForwarder.isDisposed()) {
                        liveForwarder.dispose();
                    }
                });
        });
    }

    @SuppressWarnings("unchecked")
    private Mono<List<EventEnvelope<?>>> readCatchUpBatch(
        final AtomicReference<String> replayCursor,
        final StreamReadOptions options
    ) {
        final StreamOffset<String> offset = StreamOffset.create(
            properties.getStreamKey(),
            ReadOffset.from(replayCursor.get())
        );
        return redisTemplate.opsForStream()
            .read(options, offset)
            .timeout(REDIS_TIMEOUT)
            .<EventEnvelope<?>>mapNotNull(record -> {
                final MapRecord<String, String, String> mapRecord = (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
                replayCursor.set(mapRecord.getId().getValue());
                try {
                    return envelopeCodec.fromStreamFields(mapRecord.getId().getValue(), mapRecord.getValue());
                } catch (final RuntimeException ex) {
                    log.error("Failed to decode replay record {} on '{}'", mapRecord.getId(), properties.getStreamKey(), ex);
                    return null;
                }
            })
            .collectList()
            .onErrorReturn(List.of());
    }

    private Mono<String> resolveEarliestStreamId() {
        return redisTemplate.opsForStream()
            .range(properties.getStreamKey(), Range.unbounded(), Limit.limit().count(1))
            .next()
            .timeout(REDIS_TIMEOUT)
            .map(record -> record.getId().getValue())
            .onErrorResume(ex -> Mono.empty());
    }

    private Mono<String> resolveLatestStreamId() {
        return redisTemplate.opsForStream()
            .reverseRange(properties.getStreamKey(), Range.unbounded(), Limit.limit().count(1))
            .next()
            .timeout(REDIS_TIMEOUT)
            .map(record -> record.getId().getValue())
            .defaultIfEmpty("0-0")
            .onErrorReturn("0-0");
    }

    @PreDestroy
    public void stop() {
        tailerStarted.set(false);
        final Disposable sub = this.tailerSubscription;
        if (sub != null && !sub.isDisposed()) {
            sub.dispose();
        }
        liveSink.tryEmitComplete();
    }

    void emitLiveForTest(final EventEnvelope<?> envelope) {
        liveSink.tryEmitNext(envelope);
    }

    public static boolean isValidStreamId(final String streamId) {
        if (streamId == null || streamId.isBlank()) {
            return false;
        }
        try {
            parseStreamId(streamId);
            return true;
        } catch (final NumberFormatException ex) {
            return false;
        }
    }

    public static boolean isEvicted(final String lastEventId, final String earliestRetainedId) {
        if (lastEventId == null || earliestRetainedId == null) {
            return false;
        }
        if (!isValidStreamId(lastEventId) || !isValidStreamId(earliestRetainedId)) {
            return true;
        }
        return compareStreamIds(lastEventId, earliestRetainedId) < 0;
    }

    public static int compareStreamIds(final String first, final String second) {
        final long[] a = parseStreamId(first);
        final long[] b = parseStreamId(second);
        final int cmpMs = Long.compare(a[0], b[0]);
        return cmpMs != 0 ? cmpMs : Long.compare(a[1], b[1]);
    }

    private static boolean isStrictlyAfter(final String candidateId, final String cursorId) {
        if (!isValidStreamId(candidateId) || !isValidStreamId(cursorId)) {
            return true;
        }
        return compareStreamIds(candidateId, cursorId) > 0;
    }

    private static long[] parseStreamId(final String streamId) {
        final int dash = streamId.indexOf('-');
        if (dash < 0) {
            return new long[]{Long.parseLong(streamId), 0L};
        }
        final long ms = Long.parseLong(streamId.substring(0, dash));
        final long seq = Long.parseLong(streamId.substring(dash + 1));
        return new long[]{ms, seq};
    }
}
