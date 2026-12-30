package nl.appsource.cardserver.cdc;

import com.couchbase.client.dcp.Client;
import com.couchbase.client.dcp.StreamFrom;
import com.couchbase.client.dcp.StreamTo;
import com.couchbase.client.dcp.highlevel.DatabaseChangeListener;
import com.couchbase.client.dcp.highlevel.Deletion;
import com.couchbase.client.dcp.highlevel.FlowControlMode;
import com.couchbase.client.dcp.highlevel.Mutation;
import com.couchbase.client.dcp.highlevel.StreamFailure;
import com.couchbase.client.dcp.state.SessionState;
import com.couchbase.client.dcp.state.StateFormat;
import nl.appsource.cardserver.events.EventEnvelope;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.stream.RecordId;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CouchbaseDcpStreamRunnerTest {

    private final DatabaseChangeListener dummyListener = new DatabaseChangeListener() {
        @Override
        public void onMutation(final Mutation mutation) {
        }

        @Override
        public void onDeletion(final Deletion deletion) {
        }

        @Override
        public void onFailure(final StreamFailure streamFailure) {
        }
    };

    @Test
    void clientWithoutFlowControlThrowsIllegalStateExceptionOnAutomaticListener() {
        final Client client = Client.builder()
            .seedNodes("localhost")
            .bucket("cardserver")
            .credentials("user", "pass")
            .build();

        assertThrows(IllegalStateException.class, () -> client.listener(dummyListener, FlowControlMode.AUTOMATIC));
    }

    @Test
    void clientWithFlowControlRegistersAutomaticListenerSuccessfully() {
        final CdcProperties properties = new CdcProperties();
        properties.setFlowControlBufferSize(10 * 1024 * 1024);

        final CouchbaseDcpStreamRunner runner = new CouchbaseDcpStreamRunner(
            properties,
            mock(DcpDocumentMapper.class),
            mock(RedisStreamEventPublisher.class),
            mock(RedisLeaderElector.class),
            mock(RedisDcpCheckpointStore.class)
        );

        final Client client = runner.createClient();

        assertDoesNotThrow(() -> client.listener(dummyListener, FlowControlMode.AUTOMATIC));
        runner.stop();
    }

    @Test
    void disabledPropertyPreventsRunnerStart() {
        final CdcProperties properties = new CdcProperties();
        properties.setEnabled(false);

        final CouchbaseDcpStreamRunner runner = new CouchbaseDcpStreamRunner(
            properties,
            mock(DcpDocumentMapper.class),
            mock(RedisStreamEventPublisher.class),
            mock(RedisLeaderElector.class),
            mock(RedisDcpCheckpointStore.class)
        );

        assertDoesNotThrow(runner::start);
        assertTrue(runner.isHealthy());
        runner.stop();
    }

    @Test
    void standbyInstanceRemainsHealthyWhenNotLeader() {
        final CdcProperties properties = new CdcProperties();
        final RedisLeaderElector leaderElector = mock(RedisLeaderElector.class);
        when(leaderElector.getInstanceId()).thenReturn("cdc-standby");
        when(leaderElector.tryAcquire()).thenReturn(Mono.just(false));

        final CouchbaseDcpStreamRunner runner = new CouchbaseDcpStreamRunner(
            properties,
            mock(DcpDocumentMapper.class),
            mock(RedisStreamEventPublisher.class),
            leaderElector,
            mock(RedisDcpCheckpointStore.class)
        );

        runner.runLeaderElectionCycle();

        assertFalse(runner.isLeader());
        assertTrue(runner.isHealthy());
        runner.stop();
    }

    @Test
    void leaderAcquiresLeaseResumesFromCheckpointAndStepsDownOnLostLease() {
        final CdcProperties properties = new CdcProperties();
        final RedisStreamEventPublisher publisher = mock(RedisStreamEventPublisher.class);
        final RedisLeaderElector leaderElector = mock(RedisLeaderElector.class);
        final RedisDcpCheckpointStore checkpointStore = mock(RedisDcpCheckpointStore.class);
        final Client mockClient = mock(Client.class);
        final SessionState sessionState = mock(SessionState.class);

        final byte[] savedCheckpoint = "{\"v\":1}".getBytes(StandardCharsets.UTF_8);
        when(leaderElector.getInstanceId()).thenReturn("cdc-1");
        when(leaderElector.tryAcquire()).thenReturn(Mono.just(true));
        when(leaderElector.renew()).thenReturn(Mono.just(false));
        when(checkpointStore.loadCheckpoint()).thenReturn(Mono.just(savedCheckpoint));
        when(mockClient.connect()).thenReturn(Mono.empty());
        when(mockClient.recoverOrInitializeState(eq(StateFormat.JSON), eq(savedCheckpoint), eq(StreamFrom.NOW), eq(StreamTo.INFINITY)))
            .thenReturn(Mono.empty());
        when(mockClient.startStreaming()).thenReturn(Mono.empty());
        when(mockClient.disconnect()).thenReturn(Mono.empty());
        when(mockClient.sessionState()).thenReturn(sessionState);

        final CouchbaseDcpStreamRunner runner = new CouchbaseDcpStreamRunner(
            properties,
            mock(DcpDocumentMapper.class),
            publisher,
            leaderElector,
            checkpointStore
        ) {
            @Override
            Client createClient() {
                return mockClient;
            }
        };

        runner.runLeaderElectionCycle();

        assertTrue(runner.isLeader());
        assertTrue(runner.isHealthy());
        verify(mockClient).recoverOrInitializeState(StateFormat.JSON, savedCheckpoint, StreamFrom.NOW, StreamTo.INFINITY);
        verify(publisher, never()).publish(any());

        // Lose leadership on next renewal
        runner.runLeaderElectionCycle();

        assertFalse(runner.isLeader());
        verify(mockClient).disconnect();
        verify(checkpointStore, never()).saveCheckpoint(any());
        runner.stop();
    }

    @Test
    void publishFailureExhaustionDoesNotFlowControlAckAndMarksUnhealthy() throws Exception {
        final CdcProperties properties = new CdcProperties();
        final RedisStreamEventPublisher publisher = mock(RedisStreamEventPublisher.class);
        final RedisLeaderElector leaderElector = mock(RedisLeaderElector.class);
        final RedisDcpCheckpointStore checkpointStore = mock(RedisDcpCheckpointStore.class);
        final Client mockClient = mock(Client.class);

        when(leaderElector.getInstanceId()).thenReturn("cdc-1");
        when(leaderElector.tryAcquire()).thenReturn(Mono.just(true));
        when(leaderElector.release()).thenReturn(Mono.just(true));
        when(checkpointStore.loadCheckpoint()).thenReturn(Mono.empty());
        when(mockClient.connect()).thenReturn(Mono.empty());
        when(mockClient.initializeState(StreamFrom.NOW, StreamTo.INFINITY)).thenReturn(Mono.empty());
        when(mockClient.startStreaming()).thenReturn(Mono.empty());
        when(mockClient.disconnect()).thenReturn(Mono.empty());
        when(publisher.publish(any()))
            .thenReturn(Mono.just(RecordId.of("1-0"))) // startup RESYNC
            .thenReturn(Mono.error(new RuntimeException("redis down")));

        final CouchbaseDcpStreamRunner runner = new CouchbaseDcpStreamRunner(
            properties,
            mock(DcpDocumentMapper.class),
            publisher,
            leaderElector,
            checkpointStore
        ) {
            @Override
            Client createClient() {
                return mockClient;
            }
        };

        runner.runLeaderElectionCycle();
        assertTrue(runner.isLeader());

        final AtomicBoolean acked = new AtomicBoolean(false);
        runner.publishWithManualAck(EventEnvelope.heartbeat(), "game::1", () -> acked.set(true));

        final long deadline = System.currentTimeMillis() + 5_000L;
        while (!runner.isPublishFailed() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50L);
        }

        assertTrue(runner.isPublishFailed());
        assertFalse(acked.get());
        assertFalse(runner.isHealthy());
        runner.stop();
    }
}
