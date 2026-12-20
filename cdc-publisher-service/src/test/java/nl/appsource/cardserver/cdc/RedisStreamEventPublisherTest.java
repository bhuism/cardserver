package nl.appsource.cardserver.cdc;

import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.events.RedisStreams;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.ReactiveRedisConnection;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.ReactiveStreamCommands;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.ByteBufferRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RedisStreamEventPublisherTest {

    @Test
    void publishesEnvelopeWithApproximateMaxLenTrimming() {
        final ReactiveRedisConnectionFactory connectionFactory = mock(ReactiveRedisConnectionFactory.class);
        final ReactiveRedisConnection connection = mock(ReactiveRedisConnection.class);
        final ReactiveStreamCommands streamCommands = mock(ReactiveStreamCommands.class);

        when(connectionFactory.getReactiveConnection()).thenReturn(connection);
        when(connection.streamCommands()).thenReturn(streamCommands);
        when(streamCommands.xAdd(any(ByteBufferRecord.class), any(RedisStreamCommands.XAddOptions.class)))
            .thenReturn(Mono.just(RecordId.of("1700000000000-0")));

        final CdcProperties properties = new CdcProperties();
        properties.setStreamKey(RedisStreams.DOMAIN_EVENTS);
        properties.setMaxStreamLength(5000L);

        final EventEnvelopeCodec codec = new EventEnvelopeCodec(JsonMapper.builder().build());
        final RedisStreamEventPublisher publisher = new RedisStreamEventPublisher(connectionFactory, codec, properties);

        final EventEnvelope<Void> envelope = new EventEnvelope<>("evt-1", EntityType.GAME, "game-1", OperationType.DELETE, 42L, null);

        StepVerifier.create(publisher.publish(envelope))
            .assertNext(id -> assertEquals("1700000000000-0", id.getValue()))
            .verifyComplete();

        final ArgumentCaptor<ByteBufferRecord> recordCaptor = ArgumentCaptor.forClass(ByteBufferRecord.class);
        final ArgumentCaptor<RedisStreamCommands.XAddOptions> optionsCaptor = ArgumentCaptor.forClass(RedisStreamCommands.XAddOptions.class);
        verify(streamCommands).xAdd(recordCaptor.capture(), optionsCaptor.capture());

        assertEquals(RedisStreams.DOMAIN_EVENTS, StandardCharsets.UTF_8.decode(recordCaptor.getValue().getStream()).toString());
        assertEquals(5000L, optionsCaptor.getValue().getMaxlen());
        assertTrue(optionsCaptor.getValue().isApproximateTrimming());
        verify(connection).close();
    }
}
