package nl.appsource.cardserver.cdc;

import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.ScreenOrientation;
import nl.appsource.cardserver.contracts.model.Theme;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.events.RedisStreams;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.ReactiveHashCommands;
import org.springframework.data.redis.connection.ReactiveRedisConnection;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.ReactiveStreamCommands;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.ByteBufferRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Set;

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

    @Test
    void cachesUserSubjectToIdMappingWhenPublishingUserMutation() {
        final ReactiveRedisConnectionFactory connectionFactory = mock(ReactiveRedisConnectionFactory.class);
        final ReactiveRedisConnection connection = mock(ReactiveRedisConnection.class);
        final ReactiveStreamCommands streamCommands = mock(ReactiveStreamCommands.class);
        final ReactiveHashCommands hashCommands = mock(ReactiveHashCommands.class);

        when(connectionFactory.getReactiveConnection()).thenReturn(connection);
        when(connection.streamCommands()).thenReturn(streamCommands);
        when(connection.hashCommands()).thenReturn(hashCommands);
        when(hashCommands.hSet(any(ByteBuffer.class), any(ByteBuffer.class), any(ByteBuffer.class)))
            .thenReturn(Mono.just(true));
        when(streamCommands.xAdd(any(ByteBufferRecord.class), any(RedisStreamCommands.XAddOptions.class)))
            .thenReturn(Mono.just(RecordId.of("1700000000001-0")));

        final CdcProperties properties = new CdcProperties();
        properties.setStreamKey(RedisStreams.DOMAIN_EVENTS);
        properties.setMaxStreamLength(5000L);

        final EventEnvelopeCodec codec = new EventEnvelopeCodec(JsonMapper.builder().build());
        final RedisStreamEventPublisher publisher = new RedisStreamEventPublisher(connectionFactory, codec, properties);

        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final UserDto user = new UserDto(
            "legacy-user-1", 5L, "Alice", "Alice", "alice@example.com", null, "keycloak", "kc-sub-1",
            false, GameVariant.ROTTERDAMS, ScreenOrientation.AUTO, Theme.DARK, AiRisc.MEDIUM, false,
            Set.of(), now, now, now
        );
        final EventEnvelope<UserDto> envelope = new EventEnvelope<>("evt-2", EntityType.USER, "legacy-user-1", OperationType.UPSERT, 5L, user);

        StepVerifier.create(publisher.publish(envelope))
            .assertNext(id -> assertEquals("1700000000001-0", id.getValue()))
            .verifyComplete();

        final ArgumentCaptor<ByteBuffer> keyCaptor = ArgumentCaptor.forClass(ByteBuffer.class);
        final ArgumentCaptor<ByteBuffer> fieldCaptor = ArgumentCaptor.forClass(ByteBuffer.class);
        final ArgumentCaptor<ByteBuffer> valueCaptor = ArgumentCaptor.forClass(ByteBuffer.class);
        verify(hashCommands).hSet(keyCaptor.capture(), fieldCaptor.capture(), valueCaptor.capture());

        assertEquals(RedisStreams.USER_SUBJECT_TO_ID_KEY, StandardCharsets.UTF_8.decode(keyCaptor.getValue()).toString());
        assertEquals("kc-sub-1", StandardCharsets.UTF_8.decode(fieldCaptor.getValue()).toString());
        assertEquals("legacy-user-1", StandardCharsets.UTF_8.decode(valueCaptor.getValue()).toString());
        verify(connection).close();
    }

    @Test
    void cachesEnvelopeDocumentIdAndUsesHSetNxWhenDocumentIdEqualsSubject() {
        final ReactiveRedisConnectionFactory connectionFactory = mock(ReactiveRedisConnectionFactory.class);
        final ReactiveRedisConnection connection = mock(ReactiveRedisConnection.class);
        final ReactiveStreamCommands streamCommands = mock(ReactiveStreamCommands.class);
        final ReactiveHashCommands hashCommands = mock(ReactiveHashCommands.class);

        when(connectionFactory.getReactiveConnection()).thenReturn(connection);
        when(connection.streamCommands()).thenReturn(streamCommands);
        when(connection.hashCommands()).thenReturn(hashCommands);
        when(hashCommands.hSetNX(any(ByteBuffer.class), any(ByteBuffer.class), any(ByteBuffer.class)))
            .thenReturn(Mono.just(true));
        when(streamCommands.xAdd(any(ByteBufferRecord.class), any(RedisStreamCommands.XAddOptions.class)))
            .thenReturn(Mono.just(RecordId.of("1700000000002-0")));

        final CdcProperties properties = new CdcProperties();
        properties.setStreamKey(RedisStreams.DOMAIN_EVENTS);
        properties.setMaxStreamLength(5000L);

        final EventEnvelopeCodec codec = new EventEnvelopeCodec(JsonMapper.builder().build());
        final RedisStreamEventPublisher publisher = new RedisStreamEventPublisher(connectionFactory, codec, properties);

        final Instant now = Instant.parse("2026-01-01T12:00:00Z");
        final UserDto user = new UserDto(
            "kc-sub-2", 6L, "Bob", "Bob", "bob@example.com", null, "keycloak", "kc-sub-2",
            false, GameVariant.ROTTERDAMS, ScreenOrientation.AUTO, Theme.DARK, AiRisc.MEDIUM, false,
            Set.of(), now, now, now
        );
        final EventEnvelope<UserDto> envelope = new EventEnvelope<>("evt-3", EntityType.USER, "kc-sub-2", OperationType.UPSERT, 6L, user);

        StepVerifier.create(publisher.publish(envelope))
            .assertNext(id -> assertEquals("1700000000002-0", id.getValue()))
            .verifyComplete();

        final ArgumentCaptor<ByteBuffer> keyCaptor = ArgumentCaptor.forClass(ByteBuffer.class);
        final ArgumentCaptor<ByteBuffer> fieldCaptor = ArgumentCaptor.forClass(ByteBuffer.class);
        final ArgumentCaptor<ByteBuffer> valueCaptor = ArgumentCaptor.forClass(ByteBuffer.class);
        verify(hashCommands).hSetNX(keyCaptor.capture(), fieldCaptor.capture(), valueCaptor.capture());

        assertEquals(RedisStreams.USER_SUBJECT_TO_ID_KEY, StandardCharsets.UTF_8.decode(keyCaptor.getValue()).toString());
        assertEquals("kc-sub-2", StandardCharsets.UTF_8.decode(fieldCaptor.getValue()).toString());
        assertEquals("kc-sub-2", StandardCharsets.UTF_8.decode(valueCaptor.getValue()).toString());
        verify(connection).close();
    }
}
