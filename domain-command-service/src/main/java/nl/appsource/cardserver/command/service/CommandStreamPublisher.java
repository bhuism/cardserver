package nl.appsource.cardserver.command.service;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.events.RedisStreams;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class CommandStreamPublisher {

    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(5);
    private static final long STREAM_MAX_LEN = 10_000L;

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
        log.info(
            "Sending GameEventCommand to stream '{}': uuid={}, gameId={}, userId={}, eventType={}, card={}, say={}, executionTime={}",
            RedisStreams.GAME_EVENTS,
            command.uuid(),
            command.gameId(),
            command.userId(),
            command.eventType(),
            command.card(),
            command.say(),
            command.executionTime()
        );
        final Map<String, String> fields = gameEventCommandCodec.toStreamFields(command);
        return redisTemplate.opsForStream()
            .add(
                StreamRecords.string(fields).withStreamKey(RedisStreams.GAME_EVENTS),
                RedisStreamCommands.XAddOptions.maxlen(STREAM_MAX_LEN).approximateTrimming(true)
            )
            .timeout(REDIS_TIMEOUT)
            .doOnSuccess(recordId -> log.info(
                "Sent GameEventCommand to stream '{}': recordId={}, uuid={}, gameId={}, eventType={}",
                RedisStreams.GAME_EVENTS,
                recordId,
                command.uuid(),
                command.gameId(),
                command.eventType()
            ))
            .doOnError(err -> log.error(
                "Failed to send GameEventCommand to stream '{}': uuid={}, gameId={}, eventType={}",
                RedisStreams.GAME_EVENTS,
                command.uuid(),
                command.gameId(),
                command.eventType(),
                err
            ));
    }

    public Mono<RecordId> publishUserMessage(final UserMessageDto message) {
        final String messageId = UUID.randomUUID().toString();
        log.info(
            "Sending UserMessage to stream '{}': messageId={}, senderId={}, recipients={}",
            RedisStreams.DOMAIN_EVENTS,
            messageId,
            message.senderId(),
            message.recipients()
        );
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
            .add(
                StreamRecords.string(fields).withStreamKey(RedisStreams.DOMAIN_EVENTS),
                RedisStreamCommands.XAddOptions.maxlen(STREAM_MAX_LEN).approximateTrimming(true)
            )
            .timeout(REDIS_TIMEOUT)
            .doOnSuccess(recordId -> log.info(
                "Sent UserMessage to stream '{}': recordId={}, messageId={}, senderId={}, recipients={}",
                RedisStreams.DOMAIN_EVENTS,
                recordId,
                messageId,
                message.senderId(),
                message.recipients()
            ))
            .doOnError(err -> log.error(
                "Failed to send UserMessage to stream '{}': messageId={}, senderId={}",
                RedisStreams.DOMAIN_EVENTS,
                messageId,
                message.senderId(),
                err
            ));
    }
}
