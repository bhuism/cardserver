package nl.appsource.cardserver.gameengine.service;

import nl.appsource.cardserver.contracts.model.GameEventCommand;
import reactor.core.publisher.Mono;

public interface Worker {

    Mono<Void> executeGameEvent(GameEventCommand gameEvent);
}
