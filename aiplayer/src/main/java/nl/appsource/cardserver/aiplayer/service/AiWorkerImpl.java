package nl.appsource.cardserver.aiplayer.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.GameEventType;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.rules.GameEngineImpl;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@RequiredArgsConstructor
@Slf4j
@Service
public class AiWorkerImpl implements AiWorker {

    private static final long GAME_EVENTS_MAX_LEN = 10_000L;
    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(5);
    private static final long DEDUP_TTL_MS = 10_000L;
    private static final int MAX_DEDUP_ENTRIES = 10_000;

    private final ReactiveStringRedisTemplate redisTemplate;
    private final GameEventCommandCodec gameEventCommandCodec;
    private final Map<UUID, Long> recentCommandIds = Collections.synchronizedMap(
        new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(final Map.Entry<UUID, Long> eldest) {
                return size() > MAX_DEDUP_ENTRIES;
            }
        }
    );

    @Override
    public Mono<Void> handleGameUpdate(final GameDto gameDto) {
        if (gameDto == null) {
            log.debug("AI skipping null GameDto");
            return Mono.empty();
        }
        if (gameDto.completed() || gameDto.lastTrickOpen()) {
            log.debug(
                "AI skipping game {}: completed={}, lastTrickOpen={}",
                gameDto.id(),
                gameDto.completed(),
                gameDto.lastTrickOpen()
            );
            return Mono.empty();
        }

        return Mono.fromCallable(() -> computeNextCommand(gameDto))
            .subscribeOn(Schedulers.parallel())
            .flatMap(commandOpt -> commandOpt.map(this::publishCommand).orElseGet(Mono::empty));
    }

    Optional<GameEventCommand> computeNextCommand(final GameDto gameDto) {
        final GameEngineImpl gameEngine = GameEngineImpl.fromDto(gameDto);
        if (gameEngine.isAiSay()) {
            final String aiPlayerId = gameEngine.getGame().players().get(gameEngine.calcWhoSay());
            final UUID commandId = deterministicCommandId(gameDto.id(), GameEventType.SAY, gameEngine.getTurnCount(), gameDto.say().size(), aiPlayerId);
            if (isDuplicateCommand(commandId)) {
                log.debug("Skipping duplicate AI bid command {} for game {}", commandId, gameDto.id());
                return Optional.empty();
            }
            final boolean bid = new AiPlayer(gameEngine).decideBid(aiPlayerId);
            final long executionTime = System.currentTimeMillis() + 1000L + ThreadLocalRandom.current().nextLong(1000L);
            log.info(
                "AI decided bid for game {}: uuid={}, aiPlayerId={}, bid={}, executionTime={}",
                gameDto.id(),
                commandId,
                aiPlayerId,
                bid,
                executionTime
            );
            return Optional.of(new GameEventCommand(
                commandId,
                gameDto.id(),
                aiPlayerId,
                GameEventType.SAY,
                null,
                bid,
                executionTime
            ));
        }

        if (gameEngine.isAiTurn()) {
            final String aiPlayerId = gameEngine.getGame().players().get(gameEngine.calcWhoHasTurn());
            final UUID commandId = deterministicCommandId(gameDto.id(), GameEventType.PLAY_CARD, gameEngine.getTurnCount(), gameDto.say().size(), aiPlayerId);
            if (isDuplicateCommand(commandId)) {
                log.debug("Skipping duplicate AI play command {} for game {}", commandId, gameDto.id());
                return Optional.empty();
            }
            final Card card = new AiPlayer(gameEngine).calcAiCard(aiPlayerId);
            final long firstCardExtra = gameEngine.getTurnCount() == 0 ? 2000L : 0L;
            final long fullTrickExtra = gameEngine.isFullTrick() ? 2000L : 0L;
            final long executionTime = System.currentTimeMillis() + firstCardExtra + fullTrickExtra + 1000L
                + ThreadLocalRandom.current().nextLong(1000L);
            log.info(
                "AI decided card for game {}: uuid={}, aiPlayerId={}, card={}, executionTime={}",
                gameDto.id(),
                commandId,
                aiPlayerId,
                card,
                executionTime
            );
            return Optional.of(new GameEventCommand(
                commandId,
                gameDto.id(),
                aiPlayerId,
                GameEventType.PLAY_CARD,
                card,
                null,
                executionTime
            ));
        }

        log.debug("AI taking no action for game {}: isAiSay=false, isAiTurn=false", gameDto.id());
        return Optional.empty();
    }

    static UUID deterministicCommandId(
        final String gameId,
        final GameEventType eventType,
        final int turnCount,
        final int saySize,
        final String aiPlayerId
    ) {
        final String key = gameId + ":" + eventType.name() + ":" + turnCount + ":" + saySize + ":" + aiPlayerId;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    private boolean isDuplicateCommand(final UUID commandId) {
        final long now = System.currentTimeMillis();
        synchronized (recentCommandIds) {
            final Long lastSeen = recentCommandIds.get(commandId);
            if (lastSeen != null && (now - lastSeen) < DEDUP_TTL_MS) {
                return true;
            }
            recentCommandIds.put(commandId, now);
            return false;
        }
    }

    private Mono<Void> publishCommand(final GameEventCommand command) {
        log.info(
            "AI sending GameEventCommand to stream '{}': uuid={}, gameId={}, userId={}, eventType={}, card={}, say={}, executionTime={}",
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
                RedisStreamCommands.XAddOptions.maxlen(GAME_EVENTS_MAX_LEN).approximateTrimming(true)
            )
            .timeout(REDIS_TIMEOUT)
            .doOnSuccess(recordId -> log.info(
                "AI sent GameEventCommand to stream '{}': recordId={}, uuid={}, gameId={}, eventType={}",
                RedisStreams.GAME_EVENTS,
                recordId,
                command.uuid(),
                command.gameId(),
                command.eventType()
            ))
            .doOnError(err -> log.error(
                "AI failed to send GameEventCommand to stream '{}': uuid={}, gameId={}, eventType={}",
                RedisStreams.GAME_EVENTS,
                command.uuid(),
                command.gameId(),
                command.eventType(),
                err
            ))
            .then();
    }
}
