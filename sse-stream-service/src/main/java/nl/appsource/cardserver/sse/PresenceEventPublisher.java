package nl.appsource.cardserver.sse;

import reactor.core.publisher.Mono;

public interface PresenceEventPublisher {

    Mono<Void> publishPresence(String playerId, boolean online);
}
