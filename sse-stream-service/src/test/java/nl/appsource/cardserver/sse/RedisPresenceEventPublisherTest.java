package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.events.RedisStreams;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StringRecord;
import org.springframework.data.redis.core.ReactiveStreamOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisPresenceEventPublisherTest {

    @Test
    @SuppressWarnings("unchecked")
    void publishesPresenceEventToConfiguredDomainEventsStream() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveStreamOperations<String, Object, Object> streamOps = mock(ReactiveStreamOperations.class);
        when(redisTemplate.opsForStream()).thenReturn(streamOps);
        when(streamOps.add(any(StringRecord.class), any(RedisStreamCommands.XAddOptions.class))).thenReturn(Mono.just(RecordId.of("1-0")));

        final EventEnvelopeCodec codec = new EventEnvelopeCodec(JsonMapper.builder().build());
        final SseStreamProperties properties = new SseStreamProperties();
        final RedisPresenceEventPublisher publisher = new RedisPresenceEventPublisher(redisTemplate, codec, properties);

        StepVerifier.create(publisher.publishPresence("player-1", true)).verifyComplete();

        final ArgumentCaptor<StringRecord> captor = ArgumentCaptor.forClass(StringRecord.class);
        verify(streamOps).add(captor.capture(), any(RedisStreamCommands.XAddOptions.class));

        final StringRecord record = captor.getValue();
        assertEquals(RedisStreams.DOMAIN_EVENTS, record.getStream());
        final EventEnvelope<?> restored = codec.fromStreamFields("1-0", record.getValue());
        assertEquals(EntityType.PRESENCE, restored.entityType());
        assertEquals("player-1", restored.entityId());
        assertEquals(OperationType.UPSERT, restored.operation());
        assertEquals(new PresenceDto("player-1", true), assertInstanceOf(PresenceDto.class, restored.payload()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void ignoresBlankPlayerIdAndToleratesRedisErrors() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveStreamOperations<String, Object, Object> streamOps = mock(ReactiveStreamOperations.class);
        when(redisTemplate.opsForStream()).thenReturn(streamOps);
        when(streamOps.add(any(StringRecord.class), any(RedisStreamCommands.XAddOptions.class))).thenReturn(Mono.error(new RuntimeException("redis down")));

        final EventEnvelopeCodec codec = new EventEnvelopeCodec(JsonMapper.builder().build());
        final RedisPresenceEventPublisher publisher = new RedisPresenceEventPublisher(redisTemplate, codec, new SseStreamProperties());

        StepVerifier.create(publisher.publishPresence(" ", true)).verifyComplete();
        verify(streamOps, never()).add(any(StringRecord.class), any(RedisStreamCommands.XAddOptions.class));

        StepVerifier.create(publisher.publishPresence("player-1", false)).verifyComplete();
    }
}
