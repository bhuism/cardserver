package nl.appsource.cardserver.gameengine;

import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.GameEventType;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.documents.entity.Game;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.gameengine.service.GameEventStreamConsumer;
import nl.appsource.cardserver.gameengine.service.Worker;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStreamOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GameEngineApplicationTests {

    @Test
    void sayAndPlayCardMutateGameState() {
        final Game game = new Game();
        game.setId("game-1");
        game.setDealer(0);
        game.setTrump(Suit.Hearts);
        game.setGameVariant(GameVariant.ROTTERDAMS);
        game.setPlayers(new ArrayList<>(List.of("p0", "p1", "p2", "p3")));
        game.setSay(new HashMap<>());
        game.setTurns(new ArrayList<>());
        game.setPlayerCard(new HashMap<>(Map.of(Card.Ah, 1, Card.Kh, 2)));

        final GameEngineRwImpl.UserMessenger noOp = new GameEngineRwImpl.UserMessenger() {
            @Override
            public Mono<Void> sendUserMessage(final String message) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> sendGameMessage(final String message) {
                return Mono.empty();
            }
        };

        final GameEngineRwImpl engineP1 = new GameEngineRwImpl("p1", game, noOp);
        StepVerifier.create(engineP1.say(true))
            .assertNext(updated -> assertTrue(Boolean.TRUE.equals(updated.getSay().get(1))))
            .verifyComplete();

        StepVerifier.create(engineP1.playCard(Card.Ah))
            .assertNext(updated -> assertEquals(List.of(Card.Ah), updated.getTurns()))
            .verifyComplete();
    }

    @Test
    @SuppressWarnings("unchecked")
    void gameEventStreamConsumerExecutesCommandImmediatelyAndAcknowledges() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        final ReactiveStreamOperations<String, Object, Object> streamOps = mock(ReactiveStreamOperations.class);
        when(redisTemplate.opsForStream()).thenReturn(streamOps);
        when(streamOps.createGroup(any(), any(), any())).thenReturn(Mono.just("OK"));

        final GameEventCommandCodec codec = new GameEventCommandCodec(JsonMapper.builder().build());
        final GameEventCommand command = new GameEventCommand(
            UUID.randomUUID(),
            "game-1",
            "p1",
            GameEventType.SAY,
            null,
            Boolean.TRUE
        );
        final RecordId recordId = RecordId.of("1-0");
        final MapRecord<String, Object, Object> record = StreamRecords.newRecord()
            .in(RedisStreams.GAME_EVENTS)
            .withId(recordId)
            .ofMap(new HashMap<>(codec.toStreamFields(command)));

        final AtomicBoolean emitted = new AtomicBoolean(false);
        when(streamOps.read(any(Consumer.class), any(StreamReadOptions.class), any(StreamOffset.class)))
            .thenAnswer(inv -> emitted.compareAndSet(false, true) ? Flux.just(record) : Flux.empty());
        when(streamOps.acknowledge(eq(RedisStreams.GAME_EVENTS), eq(RedisStreams.GAMEENGINE_GROUP), eq(recordId)))
            .thenReturn(Mono.just(1L));

        final Worker worker = mock(Worker.class);
        when(worker.executeGameEvent(command)).thenReturn(Mono.empty());

        final GameEventStreamConsumer consumer = new GameEventStreamConsumer(redisTemplate, codec, worker);
        consumer.start();
        try {
            verify(worker, timeout(2000)).executeGameEvent(command);
            verify(streamOps, timeout(2000)).acknowledge(RedisStreams.GAME_EVENTS, RedisStreams.GAMEENGINE_GROUP, recordId);
        } finally {
            consumer.stop();
        }
    }
}
