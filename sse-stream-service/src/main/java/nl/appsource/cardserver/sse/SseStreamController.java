package nl.appsource.cardserver.sse;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.OperationType;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import nl.appsource.cardserver.security.PlayerIdResolver;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.BufferOverflowStrategy;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

@Slf4j
@RestController
public class SseStreamController implements SseStreamApi {

    private final StreamEventSource eventSource;
    private final SseEventFilterAndSanitizer sanitizer;
    private final JwtClaimExtractor claimExtractor;
    private final PlayerIdResolver playerIdResolver;
    private final SseStreamProperties properties;
    private final Clock clock;

    public SseStreamController(
        final StreamEventSource eventSource,
        final SseEventFilterAndSanitizer sanitizer,
        final JwtClaimExtractor claimExtractor,
        final PlayerIdResolver playerIdResolver,
        final SseStreamProperties properties,
        final Clock clock
    ) {
        this.eventSource = eventSource;
        this.sanitizer = sanitizer;
        this.claimExtractor = claimExtractor;
        this.playerIdResolver = playerIdResolver;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public Flux<ServerSentEvent<EventEnvelope<?>>> streamEvents(
        final String lastEventId,
        final Jwt jwt
    ) {
        log.info("Starting event stream after event {}", lastEventId);
        final Optional<Duration> remainingOpt = computeRemainingDuration(jwt);
        if (remainingOpt.isPresent() && (remainingOpt.get().isZero() || remainingOpt.get().isNegative())) {
            return Flux.empty();
        }

        return playerIdResolver.resolveCurrentPlayerId(jwt)
            .flatMapMany(playerId -> {
                final Flux<ServerSentEvent<EventEnvelope<?>>> domainEvents = eventSource.streamEvents(lastEventId)
                    .mapNotNull(envelope -> sanitizer.filterAndSanitize(envelope, playerId).orElse(null))
                    .onBackpressureBuffer(properties.getBackpressureBufferSize(), BufferOverflowStrategy.DROP_OLDEST)
                    .map(this::toSse);

                final Flux<ServerSentEvent<EventEnvelope<?>>> heartbeats = Flux.interval(Duration.ZERO, properties.getHeartbeatInterval())
                    .onBackpressureDrop()
                    .map(tick -> ServerSentEvent.<EventEnvelope<?>>builder().comment("heartbeat").build());

                final Flux<ServerSentEvent<EventEnvelope<?>>> merged = Flux.merge(domainEvents, heartbeats);
                return remainingOpt
                    .map(duration -> merged.takeUntilOther(Mono.delay(duration)))
                    .orElse(merged);
            });
    }

    private Optional<Duration> computeRemainingDuration(final Jwt jwt) {
        return claimExtractor.extractExpiration(jwt)
            .map((final Instant exp) -> Duration.between(clock.instant(), exp).minus(properties.getJwtExpiryBuffer()));
    }

    private ServerSentEvent<EventEnvelope<?>> toSse(final EventEnvelope<?> envelope) {
        final String eventName = envelope.operation() == OperationType.RESYNC
            ? "resync"
            : (envelope.entityType() == null ? "event" : envelope.entityType().name().toLowerCase(Locale.ROOT));
        return ServerSentEvent.<EventEnvelope<?>>builder()
            .id(envelope.eventId())
            .event(eventName)
            .data(envelope)
            .build();
    }
}
