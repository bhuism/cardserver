package nl.appsource.cardserver.gameengine.service;

import nl.appsource.cardserver.contracts.model.GameEventCommand;

public interface Worker {

    void scheduleGameEvent(GameEventCommand gameEvent);

    default void scheduleGameEvent(final GameEventCommand gameEvent, final Runnable onComplete) {
        scheduleGameEvent(gameEvent);
        if (onComplete != null) {
            onComplete.run();
        }
    }

    default int getQueueSize() {
        return 0;
    }
}
