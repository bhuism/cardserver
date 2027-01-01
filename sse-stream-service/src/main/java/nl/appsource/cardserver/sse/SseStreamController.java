package nl.appsource.cardserver.sse;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.SseSessionDto;
import nl.appsource.cardserver.contracts.util.ContractUtils;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import nl.appsource.cardserver.security.PlayerIdResolver;
import nl.appsource.cardserver.webflux.ForbiddenException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.BufferOverflowStrategy;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@RestController
public class SseStreamController implements SseStreamApi {

    static final String SSE_SESSION_ID_HEADER = "X-SSE-Session-Id";

    private final StreamEventSource eventSource;
    private final SseEventFilterAndSanitizer sanitizer;
    private final JwtClaimExtractor claimExtractor;
    private final PlayerIdResolver playerIdResolver;
    private final SseSessionStore sessionStore;
    private final PresenceEventPublisher presenceEventPublisher;
    private final SseStreamProperties properties;
    private final Clock clock;
    private final Sinks.One<Void> shutdownSignal = Sinks.one();

    @Autowired
    public SseStreamController(
        final StreamEventSource eventSource,
        final SseEventFilterAndSanitizer sanitizer,
        final JwtClaimExtractor claimExtractor,
        final PlayerIdResolver playerIdResolver,
        final SseSessionStore sessionStore,
        final PresenceEventPublisher presenceEventPublisher,
        final SseStreamProperties properties,
        final Clock clock
    ) {
        this.eventSource = eventSource;
        this.sanitizer = sanitizer;
        this.claimExtractor = claimExtractor;
        this.playerIdResolver = playerIdResolver;
        this.sessionStore = sessionStore;
        this.presenceEventPublisher = presenceEventPublisher;
        this.properties = properties;
        this.clock = clock;
    }

    SseStreamController(
        final StreamEventSource eventSource,
        final SseEventFilterAndSanitizer sanitizer,
        final JwtClaimExtractor claimExtractor,
        final PlayerIdResolver playerIdResolver,
        final SseSessionStore sessionStore,
        final SseStreamProperties properties,
        final Clock clock
    ) {
        this(eventSource, sanitizer, claimExtractor, playerIdResolver, sessionStore, (playerId, online) -> Mono.empty(), properties, clock);
    }

    @Override
    public Flux<ServerSentEvent<EventEnvelope<?>>> streamEvents(
        final String lastEventId,
        final String sseSessionId,
        final Jwt jwt,
        final ServerHttpResponse response
    ) {
        log.info("Starting event stream after event {} (session {})", lastEventId, sseSessionId);
        final Optional<Duration> remainingOpt = computeRemainingDuration(jwt);
        if (remainingOpt.isPresent() && (remainingOpt.get().isZero() || remainingOpt.get().isNegative())) {
            return Flux.empty();
        }

        final Instant expiresAt = claimExtractor.extractExpiration(jwt).orElse(null);

        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMap(playerId -> sessionStore.openOrResume(sseSessionId, playerId, jwt.getSubject(), lastEventId, expiresAt)
                .onErrorResume(ex -> {
                    log.warn("Failed to persist SSE session for player {}; continuing with ephemeral session", playerId, ex);
                    final Instant now = clock.instant();
                    return Mono.just(new SseSession(
                        UUID.randomUUID().toString(),
                        playerId,
                        jwt.getSubject(),
                        "ephemeral",
                        lastEventId,
                        now,
                        now,
                        expiresAt,
                        SseSessionStatus.ACTIVE
                    ));
                }))
            .flatMapMany(session -> {
                if (response != null && !response.isCommitted()) {
                    response.getHeaders().set(SSE_SESSION_ID_HEADER, session.sessionId());
                }

                final String playerId = session.playerId();
                final Flux<ServerSentEvent<EventEnvelope<?>>> domainEvents = eventSource.streamEvents(session.lastEventId())
                    .mapNotNull(envelope -> sanitizer.filterAndSanitize(envelope, playerId).orElse(null))
                    .onBackpressureBuffer(properties.getBackpressureBufferSize(), BufferOverflowStrategy.DROP_OLDEST)
                    .concatMap(envelope -> sessionStore.recordEvent(session.sessionId(), envelope.eventId())
                        .thenReturn(envelope))
                    .doOnNext(envelope -> log.info(
                        "Sending SSE event to player {} (session {}): eventId={}, entityType={}, entityId={}, operation={}",
                        playerId,
                        session.sessionId(),
                        envelope.eventId(),
                        envelope.entityType(),
                        envelope.entityId(),
                        envelope.operation()
                    ))
                    .map(this::toSse);

                final ServerSentEvent<EventEnvelope<?>> heartbeatSse = toSse(EventEnvelope.heartbeat());
                final Mono<ServerSentEvent<EventEnvelope<?>>> initialOnlineUsers = presenceEventPublisher.publishPresence(playerId, true)
                    .onErrorResume(ex -> {
                        log.warn("Failed to publish online presence for player {}", playerId, ex);
                        return Mono.empty();
                    })
                    .then(Mono.defer(() -> {
                        final Flux<String> onlineIds = sessionStore.findOnlinePlayerIds();
                        return (onlineIds == null ? Flux.<String>empty() : onlineIds)
                            .collect(Collectors.toCollection(LinkedHashSet::new))
                            .onErrorReturn(new LinkedHashSet<>())
                            .map(ids -> {
                                ids.add(playerId);
                                return toSse(EventEnvelope.onlineUsers(ids));
                            });
                    }));
                final Flux<ServerSentEvent<EventEnvelope<?>>> heartbeats = Flux.interval(properties.getHeartbeatInterval())
                    .onBackpressureDrop()
                    .concatMap(tick -> sessionStore.touch(session.sessionId()).thenReturn(heartbeatSse));

                final Flux<ServerSentEvent<EventEnvelope<?>>> merged = Flux.concat(
                    Mono.just(heartbeatSse),
                    initialOnlineUsers,
                    Flux.merge(domainEvents, heartbeats)
                );
                final Flux<ServerSentEvent<EventEnvelope<?>>> shutdownBounded = merged.takeUntilOther(shutdownSignal.asMono());
                final Flux<ServerSentEvent<EventEnvelope<?>>> bounded = remainingOpt
                    .map(duration -> shutdownBounded.takeUntilOther(Mono.delay(duration)))
                    .orElse(shutdownBounded);

                return bounded.doFinally(signalType -> {
                    log.info("SSE stream closed for player {} (session {}, signal={})", playerId, session.sessionId(), signalType);
                    final Mono<Void> disconnectMono = sessionStore.disconnect(session.sessionId(), playerId);
                    if (disconnectMono != null) {
                        disconnectMono
                            .then(Mono.defer(() -> {
                                final Flux<SseSession> remaining = sessionStore.findActiveByPlayerId(playerId);
                                return remaining == null ? Mono.just(false) : remaining.hasElements();
                            }))
                            .flatMap(stillOnline -> Boolean.TRUE.equals(stillOnline)
                                ? Mono.empty()
                                : presenceEventPublisher.publishPresence(playerId, false))
                            .subscribe(
                                unused -> { },
                                ex -> log.warn("Failed to disconnect SSE session {}", session.sessionId(), ex)
                            );
                    }
                });
            });
    }

    private Optional<Duration> computeRemainingDuration(final Jwt jwt) {
        return claimExtractor.extractExpiration(jwt)
            .map((final Instant exp) -> Duration.between(clock.instant(), exp).minus(properties.getJwtExpiryBuffer()));
    }

    private ServerSentEvent<EventEnvelope<?>> toSse(final EventEnvelope<?> envelope) {
        final String eventName;
        if (envelope.operation() == OperationType.RESYNC) {
            eventName = "resync";
        } else if (envelope.operation() == OperationType.HEARTBEAT) {
            eventName = "heartbeat";
        } else {
            eventName = envelope.entityType() == null ? "event" : envelope.entityType().name().toLowerCase(Locale.ROOT);
        }
        return ServerSentEvent.<EventEnvelope<?>>builder()
            .id(envelope.eventId())
            .event(eventName)
            .data(envelope)
            .build();
    }

    @Override
    public Flux<SseSessionDto> getSseSessions(final Jwt jwt) {
        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMapMany(playerId -> {
                if (!ContractUtils.isAdmin(playerId)) {
                    return Flux.error(new ForbiddenException("Admin access required"));
                }
                return sessionStore.findAll()
                    .sort(Comparator
                        .comparing((final SseSession session) -> session.status() == SseSessionStatus.ACTIVE ? 0 : 1)
                        .thenComparing(SseSession::lastActivityAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .map(SseStreamController::toDto);
            });
    }

    private static SseSessionDto toDto(final SseSession session) {
        final nl.appsource.cardserver.contracts.model.SseSessionStatus dtoStatus = session.status() == null
            ? null
            : nl.appsource.cardserver.contracts.model.SseSessionStatus.valueOf(session.status().name());
        return new SseSessionDto(
            session.sessionId(),
            session.playerId(),
            session.subject(),
            session.nodeId(),
            session.lastEventId(),
            session.connectedAt(),
            session.lastActivityAt(),
            session.expiresAt(),
            dtoStatus
        );
    }

    @PreDestroy
    public void shutdown() {
        log.info("Shutting down SseStreamController; completing all active SSE streams");
        shutdownSignal.tryEmitEmpty();
    }
}
