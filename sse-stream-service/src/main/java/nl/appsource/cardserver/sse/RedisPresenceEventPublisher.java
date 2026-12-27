package nl.appsource.cardserver.sse;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Service
public class RedisPresenceEventPublisher implements PresenceEventPublisher {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final EventEnvelopeCodec envelopeCodec;
    private final SseStreamProperties properties;

    public RedisPresenceEventPublisher(
        final ReactiveStringRedisTemplate redisTemplate,
        final EventEnvelopeCodec envelopeCodec,
        final SseStreamProperties properties
    ) {
        this.redisTemplate = redisTemplate;
        this.envelopeCodec = envelopeCodec;
        this.properties = properties;
    }

    @Override
    public Mono<Void> publishPresence(final String playerId, final boolean online) {
        if (playerId == null || playerId.isBlank()) {
            return Mono.empty();
        }
        log.info(
            "Sending PRESENCE event to stream '{}': playerId={}, online={}",
            properties.getStreamKey(),
            playerId,
            online
        );
        final EventEnvelope<PresenceDto> envelope = EventEnvelope.presence(null, playerId, online);
        final Map<String, String> fields = envelopeCodec.toStreamFields(envelope);
        return redisTemplate.opsForStream()
            .add(StreamRecords.string(fields).withStreamKey(properties.getStreamKey()))
            .doOnSuccess(recordId -> log.info(
                "Sent PRESENCE event to stream '{}': recordId={}, playerId={}, online={}",
                properties.getStreamKey(),
                recordId,
                playerId,
                online
            ))
            .then()
            .onErrorResume(ex -> {
                log.warn("Failed to publish presence event for player {} (online={})", playerId, online, ex);
                return Mono.empty();
            });
    }
}
