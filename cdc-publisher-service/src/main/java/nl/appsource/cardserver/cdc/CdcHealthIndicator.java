package nl.appsource.cardserver.cdc;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.ReactiveHealthIndicator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component("cdcDcp")
public class CdcHealthIndicator implements ReactiveHealthIndicator {

    private final CouchbaseDcpStreamRunner streamRunner;

    public CdcHealthIndicator(final CouchbaseDcpStreamRunner streamRunner) {
        this.streamRunner = streamRunner;
    }

    @Override
    public Mono<Health> health() {
        return Mono.fromSupplier(() -> {
            final Health.Builder builder = streamRunner.isHealthy() ? Health.up() : Health.down();
            return builder
                .withDetail("role", streamRunner.isLeader() ? "active" : "standby")
                .withDetail("publishFailed", streamRunner.isPublishFailed())
                .withDetail("inFlightPublishes", streamRunner.getInFlightPublishes())
                .build();
        });
    }
}
