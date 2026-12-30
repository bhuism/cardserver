package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.ReactiveStreamOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RedisStreamTailerTest {

    @Test
    @SuppressWarnings("unchecked")
    void catchUpThenJoinLiveDoesNotDropLiveEventsArrivingDuringCatchUpAndDeduplicates() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveStreamOperations<String, Object, Object> streamOps = mock(ReactiveStreamOperations.class);
        final EventEnvelopeCodec codec = mock(EventEnvelopeCodec.class);
        final SseStreamProperties properties = new SseStreamProperties();
        properties.setBatchSize(10L);

        when(redisTemplate.opsForStream()).thenReturn(streamOps);

        final MapRecord<String, String, String> catchUpRecord = MapRecord.create(
            properties.getStreamKey(),
            Map.of("eventId", "101-0")
        ).withId(RecordId.of("101-0"));

        final EventEnvelope<?> event101 = EventEnvelope.resync("101-0", "catchup");
        final EventEnvelope<?> event102 = EventEnvelope.resync("102-0", "live-during-catchup");
        final EventEnvelope<?> event103 = EventEnvelope.resync("103-0", "live-after-catchup");

        when(codec.fromStreamFields(any(), any())).thenReturn((EventEnvelope) event101);

        final RedisStreamTailer tailer = new RedisStreamTailer(redisTemplate, codec, properties);

        when(streamOps.read(any(StreamReadOptions.class), any(StreamOffset.class))).thenAnswer(inv -> {
            // Simulate a duplicate (101-0) and a new live event (102-0) arriving on liveSink
            // while catch-up batch is still running before live Flux is subscribed via concat
            tailer.emitLiveForTest(event101);
            tailer.emitLiveForTest(event102);
            return Flux.just(catchUpRecord);
        });

        StepVerifier.create(tailer.catchUpThenJoinLive("100-0").take(3))
            .assertNext(env -> assertEquals("101-0", env.eventId()))
            .assertNext(env -> assertEquals("102-0", env.eventId()))
            .then(() -> tailer.emitLiveForTest(event103))
            .assertNext(env -> assertEquals("103-0", env.eventId()))
            .verifyComplete();

        tailer.stop();
    }
}
