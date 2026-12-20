package nl.appsource.cardserver.aiplayer;

import nl.appsource.cardserver.aiplayer.service.AiWorker;
import nl.appsource.cardserver.aiplayer.service.AiWorkerImpl;
import nl.appsource.cardserver.aiplayer.service.DomainEventsStreamConsumer;
import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import nl.appsource.cardserver.events.RedisStreams;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.ReactiveStreamOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiPlayerApplicationTests {

    @Test
    @SuppressWarnings("unchecked")
    void publishesDelayedAiSayCommandToGameEventsStream() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveStreamOperations<String, Object, Object> streamOps = mock(ReactiveStreamOperations.class);
        when(redisTemplate.opsForStream()).thenReturn(streamOps);
        when(streamOps.add(any(MapRecord.class))).thenReturn(Mono.just(RecordId.of("1-0")));

        final GameEventCommandCodec codec = new GameEventCommandCodec(JsonMapper.builder().build());
        final AiWorkerImpl worker = new AiWorkerImpl(redisTemplate, codec);

        final Map<Card, Integer> playerCard = new HashMap<>();
        final List<Card> allCards = Arrays.asList(Card.values());
        for (int i = 0; i < allCards.size(); i++) {
            playerCard.put(allCards.get(i), i % 4);
        }

        final String aiPlayer = "2ab5fd69a2796c4740380cd98eb7";
        final Instant now = Instant.now();
        final GameDto game = new GameDto(
            "game-1",
            10L,
            "human-0",
            List.of("human-0", aiPlayer, "human-2", "human-3"),
            0,
            Suit.Hearts,
            GameVariant.ROTTERDAMS,
            AiRisc.MEDIUM,
            null,
            0,
            false,
            false,
            Map.of(),
            List.of(),
            playerCard,
            Set.of(),
            now,
            now
        );

        StepVerifier.create(worker.handleGameUpdate(game))
            .verifyComplete();

        verify(streamOps).add(any(MapRecord.class));
        assert RedisStreams.GAME_EVENTS.equals("cardserver:game-events");
    }

    @Test
    @SuppressWarnings("unchecked")
    void domainEventsStreamConsumerStartsAndStopsCleanly() throws InterruptedException {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveStreamOperations<String, Object, Object> streamOps = mock(ReactiveStreamOperations.class);
        when(redisTemplate.opsForStream()).thenReturn(streamOps);
        when(streamOps.createGroup(any(), any(), any())).thenReturn(Mono.just("OK"));
        when(streamOps.read(any(Consumer.class), any(StreamReadOptions.class), any(StreamOffset.class))).thenReturn(Flux.empty());

        final EventEnvelopeCodec codec = mock(EventEnvelopeCodec.class);
        final AiWorker worker = mock(AiWorker.class);

        final DomainEventsStreamConsumer consumer =
            new DomainEventsStreamConsumer(redisTemplate, codec, worker);

        consumer.start();
        Thread.sleep(300);
        consumer.stop();

        verify(streamOps).createGroup(any(), any(), any());
    }

    @Test
    void testInterruptDuringStartup() throws Exception {
        final java.util.concurrent.atomic.AtomicBoolean finished = new java.util.concurrent.atomic.AtomicBoolean(false);
        final Thread mainThread = new Thread(() -> {
            AiPlayerApplication.main(new String[]{
                "--spring.main.banner-mode=off",
                "--spring.profiles.active=citest",
                "--spring.data.redis.host=localhost",
                "--spring.data.redis.port=6379"
            });
            finished.set(true);
        });

        mainThread.start();
        Thread.sleep(200); // interrupt while Spring is definitely still starting!
        mainThread.interrupt();
        mainThread.join(3000);
        org.junit.jupiter.api.Assertions.assertFalse(mainThread.isAlive());
    }

    @Test
    void mainStartsAndStopsWhenContextCloses() throws Exception {
        final java.util.concurrent.atomic.AtomicBoolean finished = new java.util.concurrent.atomic.AtomicBoolean(false);
        final Thread mainThread = new Thread(() -> {
            AiPlayerApplication.main(new String[]{
                "--spring.main.banner-mode=off",
                "--spring.profiles.active=citest",
                "--spring.data.redis.host=localhost",
                "--spring.data.redis.port=6379"
            });
            finished.set(true);
        });

        mainThread.start();
        Thread.sleep(1500);

        // Verify main thread is still alive and waiting (has not terminated prematurely)
        org.junit.jupiter.api.Assertions.assertTrue(mainThread.isAlive());
        org.junit.jupiter.api.Assertions.assertFalse(finished.get());

        // Interrupting or closing unblocks main
        mainThread.interrupt();
        mainThread.join(3000);
        org.junit.jupiter.api.Assertions.assertFalse(mainThread.isAlive());
    }
}
