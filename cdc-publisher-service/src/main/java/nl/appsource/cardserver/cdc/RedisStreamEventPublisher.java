package nl.appsource.cardserver.cdc;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.RedisUserSubjectCache;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;

@Slf4j
@Service
public class RedisStreamEventPublisher {

    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(5);

    private final ReactiveStringRedisTemplate redisTemplate;
    private final EventEnvelopeCodec envelopeCodec;
    private final CdcProperties properties;

    public RedisStreamEventPublisher(
        final ReactiveStringRedisTemplate redisTemplate,
        final EventEnvelopeCodec envelopeCodec,
        final CdcProperties properties
    ) {
        this.redisTemplate = redisTemplate;
        this.envelopeCodec = envelopeCodec;
        this.properties = properties;
    }

    public Mono<RecordId> publish(final EventEnvelope<?> envelope) {
        log.debug(
            "Sending EventEnvelope to stream '{}': eventId={}, entityType={}, entityId={}, operation={}, version={}",
            properties.getStreamKey(),
            envelope.eventId(),
            envelope.entityType(),
            envelope.entityId(),
            envelope.operation(),
            envelope.version()
        );
        final Map<String, String> stringFields = envelopeCodec.toStreamFields(envelope);
        final RedisStreamCommands.XAddOptions options = RedisStreamCommands.XAddOptions
            .maxlen(properties.getMaxStreamLength())
            .approximateTrimming(true);

        return cacheUserSubjectIfPresent(envelope)
            .then(redisTemplate.opsForStream().add(
                StreamRecords.string(stringFields).withStreamKey(properties.getStreamKey()),
                options
            ))
            .timeout(REDIS_TIMEOUT)
            .doOnSuccess(recordId -> log.debug(
                "Sent EventEnvelope to stream '{}': recordId={}, eventId={}, entityType={}, entityId={}, operation={}",
                properties.getStreamKey(),
                recordId,
                envelope.eventId(),
                envelope.entityType(),
                envelope.entityId(),
                envelope.operation()
            ))
            .doOnError(err -> log.error(
                "Failed to send EventEnvelope to stream '{}': eventId={}, entityType={}, entityId={}, operation={}",
                properties.getStreamKey(),
                envelope.eventId(),
                envelope.entityType(),
                envelope.entityId(),
                envelope.operation(),
                err
            ));
    }

    private Mono<Void> cacheUserSubjectIfPresent(final EventEnvelope<?> envelope) {
        final String documentId = envelope.entityId();
        if (envelope.payload() instanceof UserDto userDto) {
            return RedisUserSubjectCache.cacheMapping(redisTemplate, userDto.subject(), documentId, REDIS_TIMEOUT);
        }
        return Mono.empty();
    }
}
