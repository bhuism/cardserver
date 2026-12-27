package nl.appsource.cardserver.gameengine.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.ReactiveHealthIndicator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component("gameEngineStream")
public class GameEngineHealthIndicator implements ReactiveHealthIndicator {

    private final ObjectProvider<GameEventStreamConsumer> consumerProvider;

    public GameEngineHealthIndicator(final ObjectProvider<GameEventStreamConsumer> consumerProvider) {
        this.consumerProvider = consumerProvider;
    }

    @Override
    public Mono<Health> health() {
        return Mono.fromSupplier(() -> {
            final GameEventStreamConsumer consumer = consumerProvider.getIfAvailable();
            if (consumer == null) {
                return Health.up().withDetail("mode", "inactive").build();
            }
            final Health.Builder builder = consumer.isRunning() ? Health.up() : Health.down();
            return builder
                .withDetail("queuedCommands", consumer.getPendingQueueSize())
                .build();
        });
    }
}
