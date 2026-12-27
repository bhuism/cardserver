package nl.appsource.cardserver.cdc;

import com.couchbase.client.dcp.Client;
import com.couchbase.client.dcp.StreamFrom;
import com.couchbase.client.dcp.StreamTo;
import com.couchbase.client.dcp.highlevel.DatabaseChangeListener;
import com.couchbase.client.dcp.highlevel.Deletion;
import com.couchbase.client.dcp.highlevel.FlowControlMode;
import com.couchbase.client.dcp.highlevel.Mutation;
import com.couchbase.client.dcp.highlevel.StreamFailure;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.events.EventEnvelope;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Component
public class CouchbaseDcpStreamRunner {

    private static final Duration PUBLISH_RETRY_BACKOFF = Duration.ofMillis(200);
    private static final int PUBLISH_MAX_RETRIES = 3;
    private static final long RECONNECT_DELAY_SECONDS = 2L;
    private static final long SHUTDOWN_DRAIN_TIMEOUT_MS = 5_000L;

    private final CdcProperties properties;
    private final DcpDocumentMapper documentMapper;
    private final RedisStreamEventPublisher eventPublisher;

    private final AtomicBoolean streaming = new AtomicBoolean(false);
    private final AtomicBoolean stopping = new AtomicBoolean(false);
    private final AtomicInteger inFlightPublishes = new AtomicInteger(0);
    private final ScheduledExecutorService reconnectScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        final Thread t = new Thread(r, "dcp-partition-reconnect");
        t.setDaemon(true);
        return t;
    });

    private volatile Client dcpClient;

    public CouchbaseDcpStreamRunner(
        final CdcProperties properties,
        final DcpDocumentMapper documentMapper,
        final RedisStreamEventPublisher eventPublisher
    ) {
        this.properties = properties;
        this.documentMapper = documentMapper;
        this.eventPublisher = eventPublisher;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!properties.isEnabled()) {
            log.info("Couchbase DCP streaming is disabled via configuration");
            return;
        }

        final Client client = createClient();

        client.listener(new DatabaseChangeListener() {
            @Override
            public void onMutation(final Mutation mutation) {
                log.debug(
                    "Received DCP mutation: key={}, cas={}, bytes={}",
                    mutation.getKey(),
                    mutation.getCas(),
                    mutation.getContent() != null ? mutation.getContent().length : 0
                );
                documentMapper.mapMutation(mutation.getKey(), mutation.getCas(), mutation.getContent())
                    .ifPresentOrElse(
                        envelope -> publishWithManualAck(envelope, mutation.getKey(), mutation::flowControlAck),
                        () -> {
                            log.debug(
                                "Skipped DCP mutation (not mapped to domain event): key={}, cas={}",
                                mutation.getKey(),
                                mutation.getCas()
                            );
                            mutation.flowControlAck();
                        }
                    );
            }

            @Override
            public void onDeletion(final Deletion deletion) {
                log.debug("Received DCP deletion: key={}, cas={}", deletion.getKey(), deletion.getCas());
                documentMapper.mapDeletion(deletion.getKey(), deletion.getCas())
                    .ifPresentOrElse(
                        envelope -> publishWithManualAck(envelope, deletion.getKey(), deletion::flowControlAck),
                        () -> {
                            log.debug(
                                "Skipped DCP deletion (not mapped to domain event): key={}, cas={}",
                                deletion.getKey(),
                                deletion.getCas()
                            );
                            deletion.flowControlAck();
                        }
                    );
            }

            @Override
            public void onFailure(final StreamFailure streamFailure) {
                final int vbucket = streamFailure.getVbucket();
                log.error("Couchbase DCP stream failure on partition {}; scheduling restart", vbucket, streamFailure.getCause());
                if (!stopping.get()) {
                    schedulePartitionRestart(client, vbucket);
                }
            }
        }, FlowControlMode.MANUAL);

        this.dcpClient = client;
        client.connect().block();
        client.initializeState(StreamFrom.NOW, StreamTo.INFINITY).block();

        if (properties.isEmitResyncOnStartup()) {
            log.info("Emitting startup RESYNC event synchronously to stream '{}' before starting DCP streaming", properties.getStreamKey());
            try {
                eventPublisher.publish(EventEnvelope.resync(UUID.randomUUID().toString(), "cdc-startup"))
                    .block(Duration.ofSeconds(10));
            } catch (final RuntimeException err) {
                log.warn("Failed to publish startup RESYNC event", err);
            }
        }

        client.startStreaming().block();
        streaming.set(true);
        log.info("Started Couchbase DCP streaming for bucket '{}' -> Redis Stream '{}' (FlowControlMode.MANUAL)", properties.getBucket(), properties.getStreamKey());
    }

    private void publishWithManualAck(final EventEnvelope<?> envelope, final String key, final Runnable flowControlAck) {
        inFlightPublishes.incrementAndGet();
        eventPublisher.publish(envelope)
            .retryWhen(Retry.backoff(PUBLISH_MAX_RETRIES, PUBLISH_RETRY_BACKOFF)
                .doBeforeRetry(signal -> log.warn(
                    "Retrying Redis publish for DCP key {} (attempt {})",
                    key,
                    signal.totalRetries() + 1,
                    signal.failure()
                )))
            .doOnError(err -> log.error("Failed to publish DCP event for {} after retries", key, err))
            .doFinally(signal -> {
                try {
                    flowControlAck.run();
                } finally {
                    inFlightPublishes.decrementAndGet();
                }
            })
            .subscribe(
                recordId -> { },
                err -> { }
            );
    }

    private void schedulePartitionRestart(final Client client, final int vbucket) {
        reconnectScheduler.schedule(() -> {
            if (stopping.get()) {
                return;
            }
            try {
                log.info("Attempting to restart Couchbase DCP stream for partition {}", vbucket);
                client.startStreaming(List.of(vbucket)).block(Duration.ofSeconds(10));
                log.info("Successfully restarted Couchbase DCP stream for partition {}", vbucket);
            } catch (final RuntimeException ex) {
                log.error("Failed to resume Couchbase DCP stream for partition {}; will retry", vbucket, ex);
                if (!stopping.get()) {
                    schedulePartitionRestart(client, vbucket);
                }
            }
        }, RECONNECT_DELAY_SECONDS, TimeUnit.SECONDS);
    }

    public boolean isHealthy() {
        return !properties.isEnabled() || (streaming.get() && !stopping.get());
    }

    public int getInFlightPublishes() {
        return inFlightPublishes.get();
    }

    Client createClient() {
        return Client.builder()
            .seedNodes(properties.getSeedNodes())
            .bucket(properties.getBucket())
            .credentials(properties.getUsername(), properties.getPassword())
            .flowControl(properties.getFlowControlBufferSize())
            .build();
    }

    @PreDestroy
    public void stop() {
        stopping.set(true);
        streaming.set(false);
        reconnectScheduler.shutdownNow();
        final Client client = this.dcpClient;
        if (client != null) {
            log.info("Stopping Couchbase DCP client and draining {} in-flight publishes", inFlightPublishes.get());
            try {
                client.disconnect().block(Duration.ofSeconds(10));
            } catch (final RuntimeException ex) {
                log.warn("Error while disconnecting Couchbase DCP client", ex);
            }
        }
        final long deadline = System.currentTimeMillis() + SHUTDOWN_DRAIN_TIMEOUT_MS;
        while (inFlightPublishes.get() > 0 && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(50L);
            } catch (final InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }
}
