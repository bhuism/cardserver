package nl.appsource.cardserver.aiplayer.config;

import jakarta.annotation.PreDestroy;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.couchbase.repository.GameRepository;
import nl.appsource.cardserver.couchbase.utils.GameEngine;
import nl.appsource.cardserver.couchbase.utils.GameEngineImpl;
import nl.appsource.cardserver.model.Game;
import nl.appsource.cardserver.openapi.config.RedisTopics;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.stream.StreamReceiver;
import org.springframework.stereotype.Service;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.util.retry.Retry;
import tools.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

@Slf4j
@Service
@Profile({"development", "production"})
@RequiredArgsConstructor
public class RedisEventListenerImpl implements RedisEventListener, KafkaEventListener {

    private static final String GROUP_NAME = "aiWorker-aiWorker";
    private static final String CONSUMER_NAME = "aiWorker-" + UUID.randomUUID();

    private final JsonMapper jsonMapper;
    private final Environment environment;
    private final GameRepository gameRepository;
    private final ReactiveStringRedisTemplate reactiveStringRedisTemplate;
    private final StreamReceiver<String, MapRecord<String, String, String>> streamReceiver;

    @Getter
    private final Sinks.Many<GameEngine> queue = Sinks.many()
        .unicast()
        .onBackpressureBuffer();

    private Disposable subscription;

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        log.info("init()");
        if (environment.acceptsProfiles(Profiles.of("production", "development"))) {
            gameRepository.findUnfinishedGames()
                .flatMap(gameRepository::findById)
                .filter((game) -> !game.getLastTrickOpen())
                .doOnNext((game) -> log.info("AiWorker startup for game: {}", game.getId()))
                .retryWhen(Retry.backoff(10, Duration.ofSeconds(2))
                    .doBeforeRetry(retrySignal -> log.warn("Retrying initial game scan due to error: {}", retrySignal.failure().getMessage())))
                .subscribe(
                    (Game game) -> {
                        final GameEngine gameEngine = new GameEngineImpl(game);
                        if (gameEngine.isAiSay() || gameEngine.isAiTurn()) {
                            queue.emitNext(gameEngine, Sinks.EmitFailureHandler.busyLooping(Duration.ofMillis(1500)));
                        }
                    },
                    error -> log.error("Error during initial game engine scan", error)
                );

            log.info("Starting Redis stream listener on {} with group {}", RedisTopics.GAME_CHANGES, GROUP_NAME);
            final byte[] streamBytes = RedisTopics.GAME_CHANGES.getBytes(StandardCharsets.UTF_8);

            subscription = reactiveStringRedisTemplate.execute(conn ->
                conn.streamCommands().xGroupCreate(
                    ByteBuffer.wrap(streamBytes),
                    GROUP_NAME,
                    ReadOffset.latest(),
                    true
                )
            )
            .onErrorResume(e -> Mono.empty())
            .thenMany(streamReceiver.receiveAutoAck(
                Consumer.from(GROUP_NAME, CONSUMER_NAME),
                StreamOffset.create(RedisTopics.GAME_CHANGES, ReadOffset.lastConsumed())
            ))
            .retryWhen(Retry.backoff(Long.MAX_VALUE, Duration.ofSeconds(2)).maxBackoff(Duration.ofSeconds(10)))
            .subscribe(
                record -> {
                    final String payload = record.getValue().get("payload");
                    if (payload != null) {
                        try {
                            final Game game = jsonMapper.readValue(payload, Game.class);
                            final GameEngineImpl gameEngine = new GameEngineImpl(game);
                            if (gameEngine.isAiSay() || gameEngine.isAiTurn()) {
                                log.info("Processing Redis stream event for game={}", game.getId());
                                queue.emitNext(gameEngine, Sinks.EmitFailureHandler.busyLooping(Duration.ofMillis(500)));
                            } else {
                                log.info("Ignoring Redis stream event for game={}", game.getId());
                            }
                        } catch (final Exception e) {
                            log.error("Error processing Redis stream event: payload={}", payload, e);
                        }
                    }
                },
                error -> log.error("Error in Redis stream receiver for {}", RedisTopics.GAME_CHANGES, error)
            );
        }
    }

    @PreDestroy
    public void cleanup() {
        if (subscription != null && !subscription.isDisposed()) {
            subscription.dispose();
        }
    }

}
