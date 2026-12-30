package nl.appsource.cardserver.cdc;

import com.couchbase.client.dcp.Client;
import com.couchbase.client.dcp.StreamFrom;
import com.couchbase.client.dcp.StreamTo;
import com.couchbase.client.dcp.highlevel.DatabaseChangeListener;
import com.couchbase.client.dcp.highlevel.Deletion;
import com.couchbase.client.dcp.highlevel.FlowControlMode;
import com.couchbase.client.dcp.highlevel.Mutation;
import com.couchbase.client.dcp.highlevel.StreamFailure;
import com.couchbase.client.dcp.state.StateFormat;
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
import java.util.concurrent.ScheduledFuture;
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
    private static final Duration DCP_OP_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REDIS_OP_TIMEOUT = Duration.ofSeconds(5);

    private final CdcProperties properties;
    private final DcpDocumentMapper documentMapper;
    private final RedisStreamEventPublisher eventPublisher;
    private final RedisLeaderElector leaderElector;
    private final RedisDcpCheckpointStore checkpointStore;

    private final AtomicBoolean leader = new AtomicBoolean(false);
    private final AtomicBoolean streaming = new AtomicBoolean(false);
    private final AtomicBoolean stopping = new AtomicBoolean(false);
    private final AtomicBoolean publishFailed = new AtomicBoolean(false);
    private final AtomicInteger inFlightPublishes = new AtomicInteger(0);
    private final Object lifecycleLock = new Object();

    private final ScheduledExecutorService leaderScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        final Thread t = new Thread(r, "dcp-leader-election");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService reconnectScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        final Thread t = new Thread(r, "dcp-partition-reconnect");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService checkpointScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        final Thread t = new Thread(r, "dcp-checkpoint");
        t.setDaemon(true);
        return t;
    });

    private volatile Client dcpClient;
    private volatile ScheduledFuture<?> checkpointTask;

    public CouchbaseDcpStreamRunner(
        final CdcProperties properties,
        final DcpDocumentMapper documentMapper,
        final RedisStreamEventPublisher eventPublisher,
        final RedisLeaderElector leaderElector,
        final RedisDcpCheckpointStore checkpointStore
    ) {
        this.properties = properties;
        this.documentMapper = documentMapper;
        this.eventPublisher = eventPublisher;
        this.leaderElector = leaderElector;
        this.checkpointStore = checkpointStore;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!properties.isEnabled()) {
            log.info("Couchbase DCP streaming is disabled via configuration");
            return;
        }

        if (!properties.isLeaderElectionEnabled()) {
            leader.set(true);
            startDcpClient();
            return;
        }

        final long renewIntervalMs = Math.max(500L, properties.getLeaderRenewInterval().toMillis());
        log.info(
            "Starting Redis active-passive leader election for CDC instance '{}' (key='{}', lease={}ms, renew={}ms)",
            leaderElector.getInstanceId(),
            properties.getLeaderLockKey(),
            properties.getLeaderLeaseTtl().toMillis(),
            renewIntervalMs
        );
        leaderScheduler.scheduleWithFixedDelay(this::runLeaderElectionCycle, 0L, renewIntervalMs, TimeUnit.MILLISECONDS);
    }

    void runLeaderElectionCycle() {
        if (stopping.get()) {
            return;
        }
        try {
            if (!leader.get()) {
                final boolean acquired = Boolean.TRUE.equals(leaderElector.tryAcquire().block(REDIS_OP_TIMEOUT));
                if (acquired) {
                    log.info("Acquired CDC leadership for instance '{}'", leaderElector.getInstanceId());
                    leader.set(true);
                    try {
                        startDcpClient();
                    } catch (final RuntimeException ex) {
                        log.error("Failed to start Couchbase DCP client after acquiring leadership; releasing lease", ex);
                        leader.set(false);
                        stopDcpClient(false);
                        releaseLeaderLease();
                    }
                } else {
                    log.debug("CDC instance '{}' running in standby mode", leaderElector.getInstanceId());
                }
            } else {
                final boolean renewed = Boolean.TRUE.equals(leaderElector.renew().block(REDIS_OP_TIMEOUT));
                if (!renewed) {
                    log.warn("Lost CDC leadership for instance '{}'; stopping DCP client", leaderElector.getInstanceId());
                    leader.set(false);
                    stopDcpClient(false);
                }
            }
        } catch (final RuntimeException ex) {
            log.warn("Error during CDC leader election cycle for instance '{}'", leaderElector.getInstanceId(), ex);
            if (leader.getAndSet(false)) {
                stopDcpClient(false);
            }
        }
    }

    void startDcpClient() {
        synchronized (lifecycleLock) {
            if (stopping.get() || dcpClient != null) {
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
                    if (!stopping.get() && leader.get()) {
                        schedulePartitionRestart(client, vbucket);
                    }
                }
            }, FlowControlMode.MANUAL);

            this.dcpClient = client;
            client.connect().block(DCP_OP_TIMEOUT);
            final boolean resumedFromCheckpoint = initializeOrRecoverState(client);

            if (!resumedFromCheckpoint && properties.isEmitResyncOnStartup()) {
                emitResync("cdc-startup");
            }

            client.startStreaming().block(DCP_OP_TIMEOUT);
            publishFailed.set(false);
            streaming.set(true);
            startCheckpointScheduler();
            log.info(
                "Started Couchbase DCP streaming for bucket '{}' -> Redis Stream '{}' (FlowControlMode.MANUAL, resumedFromCheckpoint={})",
                properties.getBucket(),
                properties.getStreamKey(),
                resumedFromCheckpoint
            );
        }
    }

    private boolean initializeOrRecoverState(final Client client) {
        if (properties.isCheckpointEnabled()) {
            final byte[] checkpointBytes = checkpointStore.loadCheckpoint().block(REDIS_OP_TIMEOUT);
            if (checkpointBytes != null && checkpointBytes.length > 0) {
                try {
                    client.recoverOrInitializeState(StateFormat.JSON, checkpointBytes, StreamFrom.NOW, StreamTo.INFINITY)
                        .block(DCP_OP_TIMEOUT);
                    log.info("Recovered Couchbase DCP state from persisted Redis checkpoint ({} bytes)", checkpointBytes.length);
                    return true;
                } catch (final RuntimeException ex) {
                    log.warn("Failed to recover DCP state from Redis checkpoint; falling back to StreamFrom.NOW + RESYNC", ex);
                }
            }
        }
        client.initializeState(StreamFrom.NOW, StreamTo.INFINITY).block(DCP_OP_TIMEOUT);
        return false;
    }

    private void emitResync(final String reason) {
        log.info("Emitting RESYNC event ({}) synchronously to stream '{}'", reason, properties.getStreamKey());
        try {
            eventPublisher.publish(EventEnvelope.resync(UUID.randomUUID().toString(), reason))
                .block(DCP_OP_TIMEOUT);
        } catch (final RuntimeException err) {
            log.warn("Failed to publish RESYNC event ({})", reason, err);
        }
    }

    private void startCheckpointScheduler() {
        stopCheckpointScheduler();
        if (!properties.isCheckpointEnabled()) {
            return;
        }
        final long intervalMs = Math.max(1_000L, properties.getCheckpointInterval().toMillis());
        this.checkpointTask = checkpointScheduler.scheduleWithFixedDelay(
            this::persistCheckpointSafely,
            intervalMs,
            intervalMs,
            TimeUnit.MILLISECONDS
        );
    }

    private void stopCheckpointScheduler() {
        final ScheduledFuture<?> task = this.checkpointTask;
        if (task != null) {
            task.cancel(false);
            this.checkpointTask = null;
        }
    }

    void persistCheckpointSafely() {
        if (!properties.isCheckpointEnabled() || !streaming.get() || publishFailed.get() || stopping.get()) {
            return;
        }
        final Client client = this.dcpClient;
        if (client == null) {
            return;
        }
        try {
            final byte[] exported = client.sessionState().export(StateFormat.JSON);
            checkpointStore.saveCheckpoint(exported).block(REDIS_OP_TIMEOUT);
        } catch (final RuntimeException ex) {
            log.warn("Failed to persist Couchbase DCP checkpoint to Redis", ex);
        }
    }

    void publishWithManualAck(final EventEnvelope<?> envelope, final String key, final Runnable flowControlAck) {
        inFlightPublishes.incrementAndGet();
        eventPublisher.publish(envelope)
            .retryWhen(Retry.backoff(PUBLISH_MAX_RETRIES, PUBLISH_RETRY_BACKOFF)
                .doBeforeRetry(signal -> log.warn(
                    "Retrying Redis publish for DCP key {} (attempt {})",
                    key,
                    signal.totalRetries() + 1,
                    signal.failure()
                )))
            .subscribe(
                recordId -> {
                    try {
                        flowControlAck.run();
                    } finally {
                        inFlightPublishes.decrementAndGet();
                    }
                },
                err -> {
                    inFlightPublishes.decrementAndGet();
                    log.error("Exhausted Redis publish retries for DCP key {}; halting stream without acking to prevent silent data loss", key, err);
                    handleFatalPublishFailure();
                }
            );
    }

    private void handleFatalPublishFailure() {
        if (!publishFailed.compareAndSet(false, true)) {
            return;
        }
        streaming.set(false);
        reconnectScheduler.execute(() -> {
            stopDcpClient(false);
            if (properties.isLeaderElectionEnabled()) {
                leader.set(false);
                releaseLeaderLease();
            } else if (!stopping.get()) {
                reconnectScheduler.schedule(() -> {
                    if (!stopping.get()) {
                        try {
                            startDcpClient();
                        } catch (final RuntimeException ex) {
                            log.error("Failed to restart DCP client after publish failure", ex);
                        }
                    }
                }, RECONNECT_DELAY_SECONDS, TimeUnit.SECONDS);
            }
        });
    }

    private void schedulePartitionRestart(final Client client, final int vbucket) {
        reconnectScheduler.schedule(() -> {
            if (stopping.get() || !leader.get() || this.dcpClient != client) {
                return;
            }
            try {
                log.info("Attempting to restart Couchbase DCP stream for partition {}", vbucket);
                client.startStreaming(List.of(vbucket)).block(DCP_OP_TIMEOUT);
                log.info("Successfully restarted Couchbase DCP stream for partition {}", vbucket);
            } catch (final RuntimeException ex) {
                log.error("Failed to resume Couchbase DCP stream for partition {}; will retry", vbucket, ex);
                if (!stopping.get() && leader.get() && this.dcpClient == client) {
                    schedulePartitionRestart(client, vbucket);
                }
            }
        }, RECONNECT_DELAY_SECONDS, TimeUnit.SECONDS);
    }

    private void stopDcpClient(final boolean saveCheckpoint) {
        synchronized (lifecycleLock) {
            stopCheckpointScheduler();
            streaming.set(false);
            final Client client = this.dcpClient;
            this.dcpClient = null;
            if (client == null) {
                return;
            }
            log.info("Stopping Couchbase DCP client and draining {} in-flight publishes", inFlightPublishes.get());
            try {
                client.disconnect().block(DCP_OP_TIMEOUT);
            } catch (final RuntimeException ex) {
                log.warn("Error while disconnecting Couchbase DCP client", ex);
            }
            drainInFlightPublishes();
            if (saveCheckpoint && properties.isCheckpointEnabled() && !publishFailed.get()) {
                try {
                    final byte[] exported = client.sessionState().export(StateFormat.JSON);
                    checkpointStore.saveCheckpoint(exported).block(REDIS_OP_TIMEOUT);
                } catch (final RuntimeException ex) {
                    log.warn("Failed to persist final Couchbase DCP checkpoint on shutdown", ex);
                }
            }
        }
    }

    private void drainInFlightPublishes() {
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

    private void releaseLeaderLease() {
        try {
            leaderElector.release().block(REDIS_OP_TIMEOUT);
        } catch (final RuntimeException ex) {
            log.warn("Error while releasing CDC leader lease", ex);
        }
    }

    public boolean isHealthy() {
        if (!properties.isEnabled()) {
            return true;
        }
        if (stopping.get() || publishFailed.get()) {
            return false;
        }
        if (properties.isLeaderElectionEnabled()) {
            return !leader.get() || streaming.get();
        }
        return streaming.get();
    }

    public boolean isLeader() {
        return leader.get();
    }

    public boolean isPublishFailed() {
        return publishFailed.get();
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
        leaderScheduler.shutdownNow();
        reconnectScheduler.shutdownNow();
        checkpointScheduler.shutdownNow();
        final boolean wasLeader = leader.getAndSet(false);
        stopDcpClient(wasLeader);
        if (wasLeader && properties.isLeaderElectionEnabled()) {
            releaseLeaderLease();
        }
    }
}
