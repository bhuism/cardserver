package nl.appsource.cardserver.gameengine.service;

import com.couchbase.client.core.error.DocumentLockedException;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.GameEventType;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import nl.appsource.cardserver.events.RedisStreams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StringRecord;
import org.springframework.data.redis.core.ReactiveStreamOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GameEventStreamConsumerTest {

    private ReactiveStringRedisTemplate redisTemplate;
    private ReactiveStreamOperations<String, Object, Object> streamOps;
    private GameEventCommandCodec commandCodec;
    private Worker worker;
    private GameEventStreamConsumer consumer;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(ReactiveStringRedisTemplate.class);
        streamOps = mock(ReactiveStreamOperations.class);
        commandCodec = mock(GameEventCommandCodec.class);
        worker = mock(Worker.class);

        when(redisTemplate.opsForStream()).thenReturn(streamOps);
        when(streamOps.acknowledge(eq(RedisStreams.GAME_EVENTS), eq(RedisStreams.GAMEENGINE_GROUP), any(RecordId.class)))
            .thenReturn(Mono.just(1L));
        when(streamOps.add(any(StringRecord.class), any(RedisStreamCommands.XAddOptions.class)))
            .thenReturn(Mono.just(RecordId.of("999-0")));

        consumer = new GameEventStreamConsumer(redisTemplate, commandCodec, worker);
    }

    @Test
    void transientFailureLeavesRecordPendingWithoutAckOrDlq() {
        final RecordId recordId = RecordId.of("100-0");
        final MapRecord<String, String, String> record = MapRecord.create(RedisStreams.GAME_EVENTS, Map.of("k", "v")).withId(recordId);
        final GameEventCommand cmd = new GameEventCommand(UUID.randomUUID(), "game-1", "user-1", GameEventType.SAY, null, true);

        when(commandCodec.fromStreamFields(record.getValue())).thenReturn(cmd);
        when(worker.executeGameEvent(cmd)).thenReturn(Mono.error(new DocumentLockedException(null)));

        StepVerifier.create(consumer.handleRecord(record, 1L)).verifyComplete();

        verify(streamOps, never()).acknowledge(eq(RedisStreams.GAME_EVENTS), eq(RedisStreams.GAMEENGINE_GROUP), eq(recordId));
        verify(streamOps, never()).add(any(StringRecord.class), any(RedisStreamCommands.XAddOptions.class));
    }

    @Test
    void transientFailureAtMaxDeliveryAttemptsRoutesToDlqAndAcks() {
        final RecordId recordId = RecordId.of("101-0");
        final MapRecord<String, String, String> record = MapRecord.create(RedisStreams.GAME_EVENTS, Map.of("k", "v")).withId(recordId);
        final GameEventCommand cmd = new GameEventCommand(UUID.randomUUID(), "game-1", "user-1", GameEventType.SAY, null, true);

        when(commandCodec.fromStreamFields(record.getValue())).thenReturn(cmd);
        when(worker.executeGameEvent(cmd)).thenReturn(Mono.error(new DocumentLockedException(null)));

        StepVerifier.create(consumer.handleRecord(record, 5L)).verifyComplete();

        verify(streamOps).add(any(StringRecord.class), any(RedisStreamCommands.XAddOptions.class));
        verify(streamOps).acknowledge(RedisStreams.GAME_EVENTS, RedisStreams.GAMEENGINE_GROUP, recordId);
    }

    @Test
    void nonTransientExecutionFailureRoutesDirectlyToDlqAndAcks() {
        final RecordId recordId = RecordId.of("102-0");
        final MapRecord<String, String, String> record = MapRecord.create(RedisStreams.GAME_EVENTS, Map.of("k", "v")).withId(recordId);
        final GameEventCommand cmd = new GameEventCommand(UUID.randomUUID(), "game-1", "user-1", GameEventType.SAY, null, true);

        when(commandCodec.fromStreamFields(record.getValue())).thenReturn(cmd);
        when(worker.executeGameEvent(cmd)).thenReturn(Mono.error(new IllegalStateException("corrupt game state")));

        StepVerifier.create(consumer.handleRecord(record, 1L)).verifyComplete();

        verify(streamOps).add(any(StringRecord.class), any(RedisStreamCommands.XAddOptions.class));
        verify(streamOps).acknowledge(RedisStreams.GAME_EVENTS, RedisStreams.GAMEENGINE_GROUP, recordId);
    }
}
