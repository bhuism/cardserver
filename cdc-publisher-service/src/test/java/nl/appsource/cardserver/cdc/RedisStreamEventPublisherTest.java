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
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StringRecord;
import org.springframework.data.redis.core.ReactiveHashOperations;
import org.springframework.data.redis.core.ReactiveStreamOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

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
    @SuppressWarnings("unchecked")
    void publishesEnvelopeWithApproximateMaxLenTrimming() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveStreamOperations<String, Object, Object> streamOps = mock(ReactiveStreamOperations.class);

        when(redisTemplate.opsForStream()).thenReturn(streamOps);
        when(streamOps.add(any(StringRecord.class), any(RedisStreamCommands.XAddOptions.class)))
            .thenReturn(Mono.just(RecordId.of("1700000000000-0")));

        final CdcProperties properties = new CdcProperties();
        properties.setStreamKey(RedisStreams.DOMAIN_EVENTS);
        properties.setMaxStreamLength(5000L);

        final EventEnvelopeCodec codec = new EventEnvelopeCodec(JsonMapper.builder().build());
        final RedisStreamEventPublisher publisher = new RedisStreamEventPublisher(redisTemplate, codec, properties);

        final EventEnvelope<Void> envelope = new EventEnvelope<>("evt-1", EntityType.GAME, "game-1", OperationType.DELETE, 42L, null);

        StepVerifier.create(publisher.publish(envelope))
            .assertNext(id -> assertEquals("1700000000000-0", id.getValue()))
            .verifyComplete();

        final ArgumentCaptor<StringRecord> recordCaptor = ArgumentCaptor.forClass(StringRecord.class);
        final ArgumentCaptor<RedisStreamCommands.XAddOptions> optionsCaptor = ArgumentCaptor.forClass(RedisStreamCommands.XAddOptions.class);
        verify(streamOps).add(recordCaptor.capture(), optionsCaptor.capture());

        assertEquals(RedisStreams.DOMAIN_EVENTS, recordCaptor.getValue().getStream());
        assertEquals(5000L, optionsCaptor.getValue().getMaxlen());
        assertTrue(optionsCaptor.getValue().isApproximateTrimming());
    }

    @Test
    @SuppressWarnings("unchecked")
    void cachesUserSubjectToIdMappingWhenPublishingUserMutation() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveStreamOperations<String, Object, Object> streamOps = mock(ReactiveStreamOperations.class);
        final ReactiveHashOperations<String, Object, Object> hashOps = mock(ReactiveHashOperations.class);

        when(redisTemplate.opsForStream()).thenReturn(streamOps);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        when(hashOps.put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-1", "legacy-user-1"))
            .thenReturn(Mono.just(true));
        when(streamOps.add(any(StringRecord.class), any(RedisStreamCommands.XAddOptions.class)))
            .thenReturn(Mono.just(RecordId.of("1700000000001-0")));

        final CdcProperties properties = new CdcProperties();
        properties.setStreamKey(RedisStreams.DOMAIN_EVENTS);
        properties.setMaxStreamLength(5000L);

        final EventEnvelopeCodec codec = new EventEnvelopeCodec(JsonMapper.builder().build());
        final RedisStreamEventPublisher publisher = new RedisStreamEventPublisher(redisTemplate, codec, properties);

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

        verify(hashOps).put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-1", "legacy-user-1");
    }

    @Test
    @SuppressWarnings("unchecked")
    void cachesEnvelopeDocumentIdAndUsesPutIfAbsentWhenDocumentIdEqualsSubject() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveStreamOperations<String, Object, Object> streamOps = mock(ReactiveStreamOperations.class);
        final ReactiveHashOperations<String, Object, Object> hashOps = mock(ReactiveHashOperations.class);

        when(redisTemplate.opsForStream()).thenReturn(streamOps);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        when(hashOps.putIfAbsent(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-2", "kc-sub-2"))
            .thenReturn(Mono.just(true));
        when(streamOps.add(any(StringRecord.class), any(RedisStreamCommands.XAddOptions.class)))
            .thenReturn(Mono.just(RecordId.of("1700000000002-0")));

        final CdcProperties properties = new CdcProperties();
        properties.setStreamKey(RedisStreams.DOMAIN_EVENTS);
        properties.setMaxStreamLength(5000L);

        final EventEnvelopeCodec codec = new EventEnvelopeCodec(JsonMapper.builder().build());
        final RedisStreamEventPublisher publisher = new RedisStreamEventPublisher(redisTemplate, codec, properties);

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

        verify(hashOps).putIfAbsent(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-2", "kc-sub-2");
    }
}
