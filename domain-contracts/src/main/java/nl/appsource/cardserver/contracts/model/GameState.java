package nl.appsource.cardserver.contracts.model;

import java.util.List;
import java.util.Map;

public interface GameState {

    List<String> players();

    int dealer();

    Suit trump();

    GameVariant gameVariant();

    AiRisc aiRisc();

    boolean lastTrickOpen();

    Map<Integer, Boolean> say();

    List<Card> turns();

    Map<Card, Integer> playerCard();
}
