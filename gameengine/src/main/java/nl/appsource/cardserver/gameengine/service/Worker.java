package nl.appsource.cardserver.gameengine.service;

import nl.appsource.cardserver.contracts.model.GameEventCommand;

public interface Worker {

    void scheduleGameEvent(GameEventCommand gameEvent);
}
