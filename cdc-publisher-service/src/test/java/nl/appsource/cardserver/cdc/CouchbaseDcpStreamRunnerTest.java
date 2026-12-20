package nl.appsource.cardserver.cdc;

import com.couchbase.client.dcp.Client;
import com.couchbase.client.dcp.highlevel.DatabaseChangeListener;
import com.couchbase.client.dcp.highlevel.Deletion;
import com.couchbase.client.dcp.highlevel.FlowControlMode;
import com.couchbase.client.dcp.highlevel.Mutation;
import com.couchbase.client.dcp.highlevel.StreamFailure;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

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

        final DcpDocumentMapper mapper = mock(DcpDocumentMapper.class);
        final RedisStreamEventPublisher publisher = mock(RedisStreamEventPublisher.class);
        final CouchbaseDcpStreamRunner runner = new CouchbaseDcpStreamRunner(properties, mapper, publisher);

        final Client client = runner.createClient();

        assertDoesNotThrow(() -> client.listener(dummyListener, FlowControlMode.AUTOMATIC));
    }

    @Test
    void disabledPropertyPreventsRunnerStart() {
        final CdcProperties properties = new CdcProperties();
        properties.setEnabled(false);

        final DcpDocumentMapper mapper = mock(DcpDocumentMapper.class);
        final RedisStreamEventPublisher publisher = mock(RedisStreamEventPublisher.class);
        final CouchbaseDcpStreamRunner runner = new CouchbaseDcpStreamRunner(properties, mapper, publisher);

        assertDoesNotThrow(runner::start);
    }
}
