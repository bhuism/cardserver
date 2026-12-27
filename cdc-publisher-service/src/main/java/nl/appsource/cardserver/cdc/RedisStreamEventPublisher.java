package nl.appsource.cardserver.cdc;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.RedisStreams;
import org.springframework.data.redis.connection.ReactiveRedisConnection;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.ByteBufferRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
public class RedisStreamEventPublisher {

    private final ReactiveRedisConnectionFactory connectionFactory;
    private final EventEnvelopeCodec envelopeCodec;
    private final CdcProperties properties;

    public RedisStreamEventPublisher(
        final ReactiveRedisConnectionFactory connectionFactory,
        final EventEnvelopeCodec envelopeCodec,
        final CdcProperties properties
    ) {
        this.connectionFactory = connectionFactory;
        this.envelopeCodec = envelopeCodec;
        this.properties = properties;
    }

    public Mono<RecordId> publish(final EventEnvelope<?> envelope) {
        log.info(
            "Sending EventEnvelope to stream '{}': eventId={}, entityType={}, entityId={}, operation={}, version={}",
            properties.getStreamKey(),
            envelope.eventId(),
            envelope.entityType(),
            envelope.entityId(),
            envelope.operation(),
            envelope.version()
        );
        final Map<String, String> stringFields = envelopeCodec.toStreamFields(envelope);
        final Map<ByteBuffer, ByteBuffer> byteFields = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : stringFields.entrySet()) {
            byteFields.put(
                ByteBuffer.wrap(entry.getKey().getBytes(StandardCharsets.UTF_8)),
                ByteBuffer.wrap(entry.getValue().getBytes(StandardCharsets.UTF_8))
            );
        }

        final ByteBufferRecord record = StreamRecords.rawBuffer(byteFields)
            .withStreamKey(ByteBuffer.wrap(properties.getStreamKey().getBytes(StandardCharsets.UTF_8)));

        final RedisStreamCommands.XAddOptions options = RedisStreamCommands.XAddOptions
            .maxlen(properties.getMaxStreamLength())
            .approximateTrimming(true);

        return Mono.usingWhen(
            Mono.fromSupplier(connectionFactory::getReactiveConnection),
            connection -> cacheUserSubjectIfPresent(connection, envelope)
                .then(connection.streamCommands().xAdd(record, options)),
            connection -> Mono.fromRunnable(connection::close)
        ).doOnSuccess(recordId -> log.info(
            "Sent EventEnvelope to stream '{}': recordId={}, eventId={}, entityType={}, entityId={}, operation={}",
            properties.getStreamKey(),
            recordId,
            envelope.eventId(),
            envelope.entityType(),
            envelope.entityId(),
            envelope.operation()
        )).doOnError(err -> log.error(
            "Failed to send EventEnvelope to stream '{}': eventId={}, entityType={}, entityId={}, operation={}",
            properties.getStreamKey(),
            envelope.eventId(),
            envelope.entityType(),
            envelope.entityId(),
            envelope.operation(),
            err
        ));
    }

    private Mono<Void> cacheUserSubjectIfPresent(
        final ReactiveRedisConnection connection,
        final EventEnvelope<?> envelope
    ) {
        final String documentId = envelope.entityId();
        if (envelope.payload() instanceof UserDto userDto
            && userDto.subject() != null && !userDto.subject().isBlank()
            && documentId != null && !documentId.isBlank()) {
            final ByteBuffer key = ByteBuffer.wrap(RedisStreams.USER_SUBJECT_TO_ID_KEY.getBytes(StandardCharsets.UTF_8));
            final ByteBuffer field = ByteBuffer.wrap(userDto.subject().getBytes(StandardCharsets.UTF_8));
            final ByteBuffer value = ByteBuffer.wrap(documentId.getBytes(StandardCharsets.UTF_8));
            final Mono<Boolean> writeOp = userDto.subject().equals(documentId)
                ? connection.hashCommands().hSetNX(key, field, value)
                : connection.hashCommands().hSet(key, field, value);
            return writeOp
                .onErrorResume(ex -> {
                    log.warn("Failed to cache user subject mapping for subject {} -> {}", userDto.subject(), documentId, ex);
                    return Mono.empty();
                })
                .then();
        }
        return Mono.empty();
    }
}
