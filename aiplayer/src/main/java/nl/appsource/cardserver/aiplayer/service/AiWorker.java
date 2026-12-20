package nl.appsource.cardserver.aiplayer.service;

import nl.appsource.cardserver.contracts.model.GameDto;
import reactor.core.publisher.Mono;

public interface AiWorker {

    Mono<Void> handleGameUpdate(GameDto gameDto);
}
