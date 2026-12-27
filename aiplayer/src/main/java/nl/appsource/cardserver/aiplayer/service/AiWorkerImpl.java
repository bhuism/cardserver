package nl.appsource.cardserver.aiplayer.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.GameEventType;
import nl.appsource.cardserver.documents.engine.GameEngineImpl;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import nl.appsource.cardserver.events.RedisStreams;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@RequiredArgsConstructor
@Slf4j
@Service
public class AiWorkerImpl implements AiWorker {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final GameEventCommandCodec gameEventCommandCodec;

    @Override
    public Mono<Void> handleGameUpdate(final GameDto gameDto) {
        if (gameDto == null) {
            log.info("AI skipping null GameDto");
            return Mono.empty();
        }
        log.info(
            "AI handling game update: gameId={}, version={}, completed={}, lastTrickOpen={}, turns={}, say={}",
            gameDto.id(),
            gameDto.version(),
            gameDto.completed(),
            gameDto.lastTrickOpen(),
            gameDto.turns() != null ? gameDto.turns().size() : 0,
            gameDto.say()
        );
        if (gameDto.completed() || gameDto.lastTrickOpen()) {
            log.info(
                "AI skipping game {}: completed={}, lastTrickOpen={}",
                gameDto.id(),
                gameDto.completed(),
                gameDto.lastTrickOpen()
            );
            return Mono.empty();
        }

        final GameEngineImpl gameEngine = GameEngineImpl.fromDto(gameDto);
        if (gameEngine.isAiSay()) {
            final String aiPlayerId = gameEngine.getGame().getPlayers().get(gameEngine.calcWhoSay());
            final boolean bid = new AiPlayer(gameEngine).decideBid(aiPlayerId);
            final long executionTime = System.currentTimeMillis() + 1000L + ThreadLocalRandom.current().nextLong(1000L);
            log.info(
                "AI decided bid for game {}: aiPlayerId={}, bid={}, executionTime={}",
                gameDto.id(),
                aiPlayerId,
                bid,
                executionTime
            );
            final GameEventCommand command = new GameEventCommand(
                UUID.randomUUID(),
                gameDto.id(),
                aiPlayerId,
                GameEventType.SAY,
                null,
                bid,
                executionTime
            );
            return publishCommand(command);
        }

        if (gameEngine.isAiTurn()) {
            final String aiPlayerId = gameEngine.getGame().getPlayers().get(gameEngine.calcWhoHasTurn());
            final Card card = new AiPlayer(gameEngine).calcAiCard(aiPlayerId);
            final long firstCardExtra = gameEngine.getTurnCount() == 0 ? 2000L : 0L;
            final long fullTrickExtra = gameEngine.isFullTrick() ? 2000L : 0L;
            final long executionTime = System.currentTimeMillis() + firstCardExtra + fullTrickExtra + 1000L
                + ThreadLocalRandom.current().nextLong(1000L);
            log.info(
                "AI decided card for game {}: aiPlayerId={}, card={}, executionTime={}",
                gameDto.id(),
                aiPlayerId,
                card,
                executionTime
            );
            final GameEventCommand command = new GameEventCommand(
                UUID.randomUUID(),
                gameDto.id(),
                aiPlayerId,
                GameEventType.PLAY_CARD,
                card,
                null,
                executionTime
            );
            return publishCommand(command);
        }

        log.info(
            "AI taking no action for game {}: isAiSay=false, isAiTurn=false, whoSay={}, whoHasTurn={}",
            gameDto.id(),
            gameEngine.calcWhoSay(),
            gameEngine.calcWhoHasTurn()
        );
        return Mono.empty();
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
            .add(StreamRecords.string(fields).withStreamKey(RedisStreams.GAME_EVENTS))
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
