package nl.appsource.cardserver.command.service;

import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.events.RedisStreams;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

@Service
public class CommandStreamPublisher {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final GameEventCommandCodec gameEventCommandCodec;
    private final EventEnvelopeCodec eventEnvelopeCodec;

    public CommandStreamPublisher(
        final ReactiveStringRedisTemplate redisTemplate,
        final GameEventCommandCodec gameEventCommandCodec,
        final EventEnvelopeCodec eventEnvelopeCodec
    ) {
        this.redisTemplate = redisTemplate;
        this.gameEventCommandCodec = gameEventCommandCodec;
        this.eventEnvelopeCodec = eventEnvelopeCodec;
    }

    public Mono<RecordId> publishGameEvent(final GameEventCommand command) {
        final Map<String, String> fields = gameEventCommandCodec.toStreamFields(command);
        return redisTemplate.opsForStream()
            .add(StreamRecords.string(fields).withStreamKey(RedisStreams.GAME_EVENTS));
    }

    public Mono<RecordId> publishUserMessage(final UserMessageDto message) {
        final String messageId = UUID.randomUUID().toString();
        final EventEnvelope<UserMessageDto> envelope = new EventEnvelope<>(
            messageId,
            EntityType.MESSAGE,
            messageId,
            OperationType.UPSERT,
            0L,
            message
        );
        final Map<String, String> fields = eventEnvelopeCodec.toStreamFields(envelope);
        return redisTemplate.opsForStream()
            .add(StreamRecords.string(fields).withStreamKey(RedisStreams.DOMAIN_EVENTS));
    }
}
