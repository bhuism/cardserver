package nl.appsource.cardserver.cdc;

import com.couchbase.client.dcp.Client;
import com.couchbase.client.dcp.StreamFrom;
import com.couchbase.client.dcp.StreamTo;
import com.couchbase.client.dcp.highlevel.DatabaseChangeListener;
import com.couchbase.client.dcp.highlevel.Deletion;
import com.couchbase.client.dcp.highlevel.FlowControlMode;
import com.couchbase.client.dcp.highlevel.Mutation;
import jakarta.annotation.PreDestroy;
import nl.appsource.cardserver.events.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class CouchbaseDcpStreamRunner {

    private static final Logger LOG = LoggerFactory.getLogger(CouchbaseDcpStreamRunner.class);

    private final CdcProperties properties;
    private final DcpDocumentMapper documentMapper;
    private final RedisStreamEventPublisher eventPublisher;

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
            LOG.info("Couchbase DCP streaming is disabled via configuration");
            return;
        }

        final Client client = createClient();

        client.listener(new DatabaseChangeListener() {
            @Override
            public void onMutation(final Mutation mutation) {
                documentMapper.mapMutation(mutation.getKey(), mutation.getCas(), mutation.getContent())
                    .ifPresent(envelope -> eventPublisher.publish(envelope)
                        .doOnError(err -> LOG.error("Failed to publish DCP mutation for {}", mutation.getKey(), err))
                        .subscribe());
            }

            @Override
            public void onDeletion(final Deletion deletion) {
                documentMapper.mapDeletion(deletion.getKey(), deletion.getCas())
                    .ifPresent(envelope -> eventPublisher.publish(envelope)
                        .doOnError(err -> LOG.error("Failed to publish DCP deletion for {}", deletion.getKey(), err))
                        .subscribe());
            }

            @Override
            public void onFailure(final com.couchbase.client.dcp.highlevel.StreamFailure streamFailure) {
                LOG.error("Couchbase DCP stream failure on partition {}", streamFailure.getVbucket(), streamFailure.getCause());
            }
        }, FlowControlMode.AUTOMATIC);

        this.dcpClient = client;
        client.connect().block();
        client.initializeState(StreamFrom.NOW, StreamTo.INFINITY).block();
        client.startStreaming().block();
        LOG.info("Started Couchbase DCP streaming for bucket '{}' -> Redis Stream '{}'", properties.getBucket(), properties.getStreamKey());

        if (properties.isEmitResyncOnStartup()) {
            eventPublisher.publish(EventEnvelope.resync(UUID.randomUUID().toString(), "cdc-startup"))
                .doOnError(err -> LOG.warn("Failed to publish startup RESYNC event", err))
                .subscribe();
        }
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
        final Client client = this.dcpClient;
        if (client != null) {
            LOG.info("Stopping Couchbase DCP client");
            client.disconnect().block();
        }
    }
}
