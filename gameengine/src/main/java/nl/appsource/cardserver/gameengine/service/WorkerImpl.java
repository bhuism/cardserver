package nl.appsource.cardserver.gameengine.service;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.contracts.util.ContractUtils;
import nl.appsource.cardserver.documents.engine.GameEngineImpl;
import nl.appsource.cardserver.documents.entity.Game;
import nl.appsource.cardserver.documents.repository.BoomRepository;
import nl.appsource.cardserver.documents.repository.GameRepository;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.gameengine.GameEngineRwImpl;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static java.lang.Math.max;
import static java.lang.Runtime.getRuntime;
import static java.lang.System.currentTimeMillis;

@RequiredArgsConstructor
@Slf4j
@Service
@Profile("!citest")
public class WorkerImpl implements Worker {

    private final GameRepository gameRepository;
    private final UserRepository userRepository;
    private final BoomRepository boomRepository;
    private final Environment environment;
    private final ReactiveStringRedisTemplate redisTemplate;
    private final EventEnvelopeCodec eventEnvelopeCodec;

    private final PriorityQueue<GameEventCommand> eventQueue =
        new PriorityQueue<>(Comparator.comparingLong(GameEventCommand::executionTime));

    private final ScheduledExecutorService scheduler =
        Executors.newScheduledThreadPool(max(1, getRuntime().availableProcessors() - 1));

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        log.info("Initializing GameEngine WorkerImpl");

        final GameEngineRwImpl.UserMessenger noOpMessenger = new GameEngineRwImpl.UserMessenger() {
            @Override
            public Mono<Void> sendUserMessage(final String message) {
                return Mono.empty();
            }

            @Override
            public Mono<Void> sendGameMessage(final String message) {
                return Mono.empty();
            }
        };

        if (environment.acceptsProfiles(Profiles.of("production", "development"))) {
            gameRepository.findUnfinishedGames()
                .flatMap(gameRepository::findById)
                .map(game -> new GameEngineRwImpl(null, game, noOpMessenger))
                .flatMap(GameEngineRwImpl::rotateTrump)
                .flatMap(gameRepository::save)
                .retryWhen(Retry.backoff(10, Duration.ofSeconds(2))
                    .doBeforeRetry(retrySignal -> log.warn("Retrying initial game rotation: {}", retrySignal.failure().getMessage())))
                .subscribe(
                    game -> log.debug("Initial game rotation successful: {}", game.getId()),
                    error -> log.error("Error during initial game rotation", error)
                );
        }

        scheduler.scheduleWithFixedDelay(this::processDueEvents, 5000, 500, TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    public void destroy() {
        scheduler.shutdown();
    }

    private void processDueEvents() {
        final GameEventCommand eventToExecute;
        synchronized (eventQueue) {
            final GameEventCommand head = eventQueue.peek();
            if (head != null && head.executionTime() <= currentTimeMillis()) {
                eventToExecute = eventQueue.poll();
            } else {
                eventToExecute = null;
            }
        }
        if (eventToExecute != null) {
            log.info(
                "Dequeued due GameEventCommand for execution: uuid={}, gameId={}, userId={}, eventType={}, card={}, say={}",
                eventToExecute.uuid(),
                eventToExecute.gameId(),
                eventToExecute.userId(),
                eventToExecute.eventType(),
                eventToExecute.card(),
                eventToExecute.say()
            );
            executeSynchronious(eventToExecute)
                .doOnError(t -> log.error("Error executing scheduled event {}", eventToExecute.uuid(), t))
                .onErrorComplete()
                .subscribe();
        }
    }

    public Mono<Void> executeSynchronious(final GameEventCommand gameEvent) {
        log.info(
            "Executing GameEventCommand: uuid={}, gameId={}, userId={}, eventType={}, card={}, say={}",
            gameEvent.uuid(),
            gameEvent.gameId(),
            gameEvent.userId(),
            gameEvent.eventType(),
            gameEvent.card(),
            gameEvent.say()
        );
        return Mono.just(gameEvent.gameId())
            .flatMap(id -> gameRepository.lock(id, Duration.ofMillis(500), Game.class))
            .retryWhen(Retry.backoff(5, Duration.ofMillis(100))
                .doAfterRetry(retrySignal -> log.info("Retrying lock: {}", retrySignal)))
            .flatMap(entry -> Mono.usingWhen(
                Mono.just(entry),
                e -> {
                    final Game game = e.getKey();
                    final long cas = e.getValue();
                    log.info("Acquired lock for game {} (cas={}) for event {}", game.getId(), cas, gameEvent.uuid());
                    return Mono.just(game)
                        .filter(g -> {
                            final boolean authorized = gameEvent.userId() == null
                                || ContractUtils.isAiPlayer(gameEvent.userId())
                                || gameEvent.userId().equals(g.getCreator())
                                || g.getPlayers().contains(gameEvent.userId());
                            if (!authorized) {
                                log.info(
                                    "Skipping event {} for game {}: userId={} not authorized (creator={}, players={})",
                                    gameEvent.uuid(),
                                    g.getId(),
                                    gameEvent.userId(),
                                    g.getCreator(),
                                    g.getPlayers()
                                );
                            }
                            return authorized;
                        })
                        .map(g -> {
                            final GameEngineRwImpl.UserMessenger userMessenger = new GameEngineRwImpl.UserMessenger() {
                                @Override
                                public Mono<Void> sendUserMessage(final String message) {
                                    return publishMessage(gameEvent.userId(), Set.of(gameEvent.userId()), message);
                                }

                                @Override
                                public Mono<Void> sendGameMessage(final String message) {
                                    return publishMessage(gameEvent.userId(), new HashSet<>(game.getPlayers()), message);
                                }
                            };
                            return new GameEngineRwImpl(gameEvent.userId(), game, userMessenger);
                        })
                        .filter(gameEngine -> {
                            if (gameEngine.gameEngine().isCompleted()) {
                                log.info("Skipping event {} for game {}: game is already completed", gameEvent.uuid(), game.getId());
                                return false;
                            }
                            return true;
                        })
                        .flatMap(gameEngineRw -> switch (gameEvent.eventType()) {
                            case OPEN_LAST_TRICK -> gameEngineRw.openLastTrick();
                            case CLOSE_LAST_TRICK -> gameEngineRw.closeLastTrick();
                            case PLAY_CARD -> gameEngineRw.playCard(Optional.ofNullable(gameEvent.card()).orElseThrow());
                            case SAY -> gameEngineRw.say(gameEvent.say());
                            case CLAIM_ROEM -> gameEngineRw.claimRoem();
                            case CLAIM_VERZAKEN -> claimVerzaken(gameEvent.userId(), game.getId());
                            default -> Mono.empty();
                        })
                        .flatMap(updatedGame -> gameRepository.updateLocked(updatedGame.getId(), updatedGame, cas)
                            .doOnSuccess(unused -> log.info(
                                "Saved updated game {} to Couchbase after event {} (turns={}, say={})",
                                updatedGame.getId(),
                                gameEvent.uuid(),
                                updatedGame.getTurns() != null ? updatedGame.getTurns().size() : 0,
                                updatedGame.getSay()
                            ))
                            .thenReturn(updatedGame))
                        .flatMap(updatedGame -> {
                            if (updatedGame.getBoomId() != null) {
                                return boomRepository.findById(updatedGame.getBoomId())
                                    .flatMap(boomRepository::save)
                                    .thenReturn(updatedGame);
                            }
                            return Mono.just(updatedGame);
                        })
                        .switchIfEmpty(Mono.fromRunnable(() -> log.info(
                            "No game state update saved for event {} (gameId={}, eventType={})",
                            gameEvent.uuid(),
                            game.getId(),
                            gameEvent.eventType()
                        )));
                },
                e -> Mono.empty(),
                (e, err) -> {
                    log.error("Error during update, unlocking game: {}", e.getKey().getId());
                    return gameRepository.unLockNoSave(e.getKey().getId(), e.getValue())
                        .onErrorResume(unlockError -> Mono.empty());
                },
                e -> gameRepository.unLockNoSave(e.getKey().getId(), e.getValue())
                    .onErrorResume(unlockError -> Mono.empty())
            ))
            .onErrorResume(throwable -> {
                log.error("executeSynchronious() failed for game {}", gameEvent.gameId(), throwable);
                if (gameEvent.userId() != null) {
                    final String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
                    return publishMessage(gameEvent.userId(), Set.of(gameEvent.userId()), message).then(Mono.<Game>empty());
                }
                return Mono.empty();
            })
            .then();
    }

    @Override
    public void scheduleGameEvent(final GameEventCommand gameEvent) {
        if (gameEvent == null || gameEvent.gameId() == null || gameEvent.eventType() == null) {
            log.error("Refusing to schedule invalid game event: {}", gameEvent);
            return;
        }
        log.info(
            "Scheduled GameEventCommand: uuid={}, gameId={}, userId={}, eventType={}, card={}, say={}, executionTime={}, delayMs={}",
            gameEvent.uuid(),
            gameEvent.gameId(),
            gameEvent.userId(),
            gameEvent.eventType(),
            gameEvent.card(),
            gameEvent.say(),
            gameEvent.executionTime(),
            gameEvent.executionTime() - currentTimeMillis()
        );
        synchronized (eventQueue) {
            eventQueue.add(gameEvent);
        }
    }

    public Mono<Game> claimVerzaken(final String userId, final String gameId) {
        return gameRepository.findById(gameId)
            .map(GameEngineImpl::new)
            .flatMap(gameEngine -> {
                final int slagNr = gameEngine.calcTricksPlayed();
                final int laatsteCompleteSlag = slagNr - (slagNr > 0 && gameEngine.getTurnCount() % 4 == 0 ? 1 : 0);

                return Flux.just(0, 1, 2, 3)
                    .filter(playerNr -> gameEngine.verzaakt(laatsteCompleteSlag, playerNr))
                    .collectList()
                    .flatMap(verzaakteSpelers -> {
                        if (verzaakteSpelers.isEmpty()) {
                            return publishMessage(userId, Set.of(userId), "Er is niet verzaakt in slag " + laatsteCompleteSlag);
                        }
                        return Flux.fromIterable(verzaakteSpelers)
                            .flatMap(playerNr -> userRepository.findById(gameEngine.getGame().getPlayers().get(playerNr))
                                .flatMap(player -> publishMessage(
                                    userId,
                                    Set.of(userId),
                                    "Er is verzaakt in slag " + laatsteCompleteSlag + " door " + player.getDisplayName()
                                )))
                            .then();
                    });
            })
            .then(Mono.empty());
    }

    private Mono<Void> publishMessage(final String senderId, final Set<String> recipients, final String text) {
        if (recipients == null || recipients.isEmpty()) {
            return Mono.empty();
        }
        final String messageId = UUID.randomUUID().toString();
        final UserMessageDto dto = new UserMessageDto(senderId, recipients, text);
        final EventEnvelope<UserMessageDto> envelope = new EventEnvelope<>(
            messageId,
            EntityType.MESSAGE,
            messageId,
            OperationType.UPSERT,
            0L,
            dto
        );
        final Map<String, String> fields = eventEnvelopeCodec.toStreamFields(envelope);
        log.info(
            "Sending UserMessage to stream '{}': messageId={}, senderId={}, recipients={}, text={}",
            RedisStreams.DOMAIN_EVENTS,
            messageId,
            senderId,
            recipients,
            text
        );
        return redisTemplate.opsForStream()
            .add(StreamRecords.string(fields).withStreamKey(RedisStreams.DOMAIN_EVENTS))
            .doOnSuccess(recordId -> log.info(
                "Sent UserMessage to stream '{}': recordId={}, messageId={}, senderId={}, recipients={}",
                RedisStreams.DOMAIN_EVENTS,
                recordId,
                messageId,
                senderId,
                recipients
            ))
            .then();
    }
}
