package nl.appsource.cardserver.sse;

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
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
public class RedisStreamTailer implements StreamEventSource {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final EventEnvelopeCodec envelopeCodec;
    private final SseStreamProperties properties;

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
        log.info("Starting RedisStreamTailer on stream '{}' from lastEventId={}", properties.getStreamKey(), lastEventId);
        if (lastEventId == null || lastEventId.isBlank()) {
            return resolveLatestStreamId()
                .flatMapMany(this::tailFromOffset);
        }

        return resolveEarliestStreamId()
            .flatMapMany(earliestId -> {
                if (isEvicted(lastEventId, earliestId)) {
                    return resolveLatestStreamId()
                        .flatMapMany(latestId -> Flux.concat(
                            Mono.just(EventEnvelope.resync(latestId, "evicted-last-event-id")),
                            tailFromOffset(latestId)
                        ));
                }
                return tailFromOffset(lastEventId);
            })
            .switchIfEmpty(Flux.defer(() -> tailFromOffset("0-0")));
    }

    private Mono<String> resolveEarliestStreamId() {
        return redisTemplate.opsForStream()
            .range(properties.getStreamKey(), Range.unbounded(), Limit.limit().count(1))
            .next()
            .map(record -> record.getId().getValue());
    }

    private Mono<String> resolveLatestStreamId() {
        return redisTemplate.opsForStream()
            .reverseRange(properties.getStreamKey(), Range.unbounded(), Limit.limit().count(1))
            .next()
            .map(record -> record.getId().getValue())
            .defaultIfEmpty("0-0");
    }

    @SuppressWarnings("unchecked")
    private Flux<EventEnvelope<?>> tailFromOffset(final String initialOffset) {
        log.info("Tailing Redis stream '{}' from offset {}", properties.getStreamKey(), initialOffset);
        final AtomicReference<String> cursor = new AtomicReference<>(initialOffset);
        return Flux.interval(java.time.Duration.ZERO, properties.getPollInterval())
            .onBackpressureDrop()
            .concatMap(tick -> {
                final StreamOffset<String> offset = StreamOffset.create(
                    properties.getStreamKey(),
                    ReadOffset.from(cursor.get())
                );
                final StreamReadOptions options = StreamReadOptions.empty()
                    .count(properties.getBatchSize());

                return redisTemplate.opsForStream()
                    .read(options, offset)
                    .map(record -> {
                        final MapRecord<String, String, String> mapRecord = (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
                        cursor.set(mapRecord.getId().getValue());
                        final EventEnvelope<?> envelope = envelopeCodec.fromStreamRecord(mapRecord);
                        log.info(
                            "Received record from stream '{}': recordId={}, eventId={}, entityType={}, entityId={}, operation={}",
                            properties.getStreamKey(),
                            mapRecord.getId(),
                            envelope.eventId(),
                            envelope.entityType(),
                            envelope.entityId(),
                            envelope.operation()
                        );
                        return envelope;
                    });
            });
    }

    public static boolean isEvicted(final String lastEventId, final String earliestRetainedId) {
        if (lastEventId == null || earliestRetainedId == null) {
            return false;
        }
        return compareStreamIds(lastEventId, earliestRetainedId) < 0;
    }

    public static int compareStreamIds(final String first, final String second) {
        final long[] a = parseStreamId(first);
        final long[] b = parseStreamId(second);
        final int cmpMs = Long.compare(a[0], b[0]);
        return cmpMs != 0 ? cmpMs : Long.compare(a[1], b[1]);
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
