package nl.appsource.cardserver.gameengine.service;

import com.couchbase.client.core.error.AmbiguousTimeoutException;
import com.couchbase.client.core.error.CasMismatchException;
import com.couchbase.client.core.error.DocumentLockedException;
import com.couchbase.client.core.error.UnambiguousTimeoutException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.GameEventCommand;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.contracts.util.ContractUtils;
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
import nl.appsource.cardserver.rules.GameEngineImpl;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@RequiredArgsConstructor
@Slf4j
@Service
@Profile("!citest")
public class WorkerImpl implements Worker {

    private static final Duration LOCK_DURATION = Duration.ofSeconds(2);
    private static final Duration REDIS_TIMEOUT = Duration.ofSeconds(5);
    private static final long DOMAIN_EVENTS_MAX_LEN = 10_000L;

    private final GameRepository gameRepository;
    private final UserRepository userRepository;
    private final BoomRepository boomRepository;
    private final Environment environment;
    private final ReactiveStringRedisTemplate redisTemplate;
    private final EventEnvelopeCodec eventEnvelopeCodec;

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
                .flatMap(gameId -> rotateTrumpWithLock(gameId, noOpMessenger))
                .retryWhen(Retry.backoff(10, Duration.ofSeconds(2))
                    .doBeforeRetry(retrySignal -> log.warn("Retrying initial game rotation: {}", retrySignal.failure().getMessage())))
                .subscribe(
                    game -> log.debug("Initial game rotation successful: {}", game.getId()),
                    error -> log.error("Error during initial game rotation", error)
                );
        }
    }

    Mono<Game> rotateTrumpWithLock(final String gameId, final GameEngineRwImpl.UserMessenger messenger) {
        return gameRepository.lock(gameId, LOCK_DURATION, Game.class)
            .retryWhen(Retry.backoff(5, Duration.ofMillis(100))
                .filter(WorkerImpl::isTransientLockError)
                .doAfterRetry(retrySignal -> log.info("Retrying transient lock error during startup rotation for game {}: {}",
                    gameId, retrySignal.failure().getMessage())))
            .flatMap(entry -> {
                final AtomicBoolean updated = new AtomicBoolean(false);
                return Mono.usingWhen(
                    Mono.just(entry),
                    e -> {
                        final Game game = e.getKey();
                        final long cas = e.getValue();
                        return new GameEngineRwImpl(null, game, messenger)
                            .rotateTrump()
                            .flatMap(updatedGame -> gameRepository.updateLocked(updatedGame.getId(), updatedGame, cas)
                                .doOnSuccess(unused -> updated.set(true))
                                .thenReturn(updatedGame));
                    },
                    e -> updated.get()
                        ? Mono.empty()
                        : gameRepository.unLockNoSave(e.getKey().getId(), e.getValue())
                            .onErrorResume(unlockError -> Mono.empty()),
                    (e, err) -> gameRepository.unLockNoSave(e.getKey().getId(), e.getValue())
                        .onErrorResume(unlockError -> Mono.empty()),
                    e -> gameRepository.unLockNoSave(e.getKey().getId(), e.getValue())
                        .onErrorResume(unlockError -> Mono.empty())
                );
            });
    }

    @Override
    public Mono<Void> executeGameEvent(final GameEventCommand gameEvent) {
        if (gameEvent == null || gameEvent.gameId() == null || gameEvent.eventType() == null) {
            log.error("Refusing to execute invalid game event: {}", gameEvent);
            return Mono.empty();
        }
        return executeSynchronious(gameEvent);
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
            .flatMap(id -> gameRepository.lock(id, LOCK_DURATION, Game.class))
            .retryWhen(Retry.backoff(5, Duration.ofMillis(100))
                .filter(WorkerImpl::isTransientLockError)
                .doAfterRetry(retrySignal -> log.info("Retrying transient lock error: {}", retrySignal.failure().getMessage())))
            .flatMap(entry -> {
                final AtomicBoolean updated = new AtomicBoolean(false);
                return Mono.usingWhen(
                    Mono.just(entry),
                    e -> {
                        final Game game = e.getKey();
                        final long cas = e.getValue();
                        log.info("Acquired lock for game {} (cas={}) for event {}", game.getId(), cas, gameEvent.uuid());
                        return Mono.just(game)
                            .filter(g -> {
                                final boolean authorized = gameEvent.userId() == null
                                    || ContractUtils.isAiPlayer(gameEvent.userId())
                                    || g.getPlayers().contains(gameEvent.userId());
                                if (!authorized) {
                                    log.info(
                                        "Skipping event {} for game {}: userId={} not seated (creator={}, players={})",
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
                                .doOnSuccess(unused -> {
                                    updated.set(true);
                                    log.info(
                                        "Saved updated game {} to Couchbase after event {} (turns={}, say={})",
                                        updatedGame.getId(),
                                        gameEvent.uuid(),
                                        updatedGame.getTurns() != null ? updatedGame.getTurns().size() : 0,
                                        updatedGame.getSay()
                                    );
                                })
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
                    e -> {
                        if (updated.get()) {
                            return Mono.empty();
                        }
                        log.debug("Releasing unchanged lock for game {}", e.getKey().getId());
                        return gameRepository.unLockNoSave(e.getKey().getId(), e.getValue())
                            .onErrorResume(unlockError -> Mono.empty());
                    },
                    (e, err) -> {
                        log.error("Error during update, unlocking game: {}", e.getKey().getId());
                        return gameRepository.unLockNoSave(e.getKey().getId(), e.getValue())
                            .onErrorResume(unlockError -> Mono.empty());
                    },
                    e -> gameRepository.unLockNoSave(e.getKey().getId(), e.getValue())
                        .onErrorResume(unlockError -> Mono.empty())
                );
            })
            .onErrorResume(throwable -> {
                log.error("executeSynchronious() failed for game {}", gameEvent.gameId(), throwable);
                if (gameEvent.userId() != null) {
                    final String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
                    return publishMessage(gameEvent.userId(), Set.of(gameEvent.userId()), message)
                        .onErrorResume(msgErr -> Mono.empty())
                        .then(Mono.error(throwable));
                }
                return Mono.error(throwable);
            })
            .then();
    }

    static boolean isTransientLockError(final Throwable throwable) {
        return throwable instanceof DocumentLockedException
            || throwable instanceof CasMismatchException
            || throwable instanceof AmbiguousTimeoutException
            || throwable instanceof UnambiguousTimeoutException;
    }

    public Mono<Game> claimVerzaken(final String userId, final String gameId) {
        return gameRepository.findById(gameId)
            .map(game -> new GameEngineImpl(game.asGameState()))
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
                            .flatMap(playerNr -> userRepository.findById(gameEngine.getGame().players().get(playerNr))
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
            .add(
                StreamRecords.string(fields).withStreamKey(RedisStreams.DOMAIN_EVENTS),
                RedisStreamCommands.XAddOptions.maxlen(DOMAIN_EVENTS_MAX_LEN).approximateTrimming(true)
            )
            .timeout(REDIS_TIMEOUT)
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
