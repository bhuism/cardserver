package nl.appsource.cardserver.aiplayer.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.ReactiveHealthIndicator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component("aiPlayerStream")
public class AiPlayerHealthIndicator implements ReactiveHealthIndicator {

    private final ObjectProvider<DomainEventsStreamConsumer> consumerProvider;

    public AiPlayerHealthIndicator(final ObjectProvider<DomainEventsStreamConsumer> consumerProvider) {
        this.consumerProvider = consumerProvider;
    }

    @Override
    public Mono<Health> health() {
        return Mono.fromSupplier(() -> {
            final DomainEventsStreamConsumer consumer = consumerProvider.getIfAvailable();
            if (consumer == null) {
                return Health.up().withDetail("mode", "inactive").build();
            }
            return (consumer.isRunning() ? Health.up() : Health.down()).build();
        });
    }
}
