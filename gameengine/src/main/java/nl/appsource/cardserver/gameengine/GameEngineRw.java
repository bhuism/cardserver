package nl.appsource.cardserver.gameengine;

import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.documents.entity.Game;
import reactor.core.publisher.Mono;

public interface GameEngineRw {

    Mono<Game> playCard(Card card);

    Mono<Game> say(Boolean say);

    Mono<Game> openLastTrick();

    Mono<Game> closeLastTrick();

    Mono<Game> claimRoem();
}
