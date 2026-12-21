package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.events.RedisStreams;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "cardserver.sse")
public class SseStreamProperties {

    private String streamKey = RedisStreams.DOMAIN_EVENTS;
    private Duration pollInterval = Duration.ofMillis(250);
    private Duration heartbeatInterval = Duration.ofSeconds(20);
    private Duration jwtExpiryBuffer = Duration.ofSeconds(10);
    private int backpressureBufferSize = 256;
    private long batchSize = 100L;
    private String queryServiceUrl = "";

    public String getStreamKey() {
        return streamKey;
    }

    public void setStreamKey(final String value) {
        this.streamKey = value;
    }

    public Duration getPollInterval() {
        return pollInterval;
    }

    public void setPollInterval(final Duration value) {
        this.pollInterval = value;
    }

    public Duration getHeartbeatInterval() {
        return heartbeatInterval;
    }

    public void setHeartbeatInterval(final Duration value) {
        this.heartbeatInterval = value;
    }

    public Duration getJwtExpiryBuffer() {
        return jwtExpiryBuffer;
    }

    public void setJwtExpiryBuffer(final Duration value) {
        this.jwtExpiryBuffer = value;
    }

    public int getBackpressureBufferSize() {
        return backpressureBufferSize;
    }

    public void setBackpressureBufferSize(final int value) {
        this.backpressureBufferSize = value;
    }

    public long getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(final long value) {
        this.batchSize = value;
    }

    public String getQueryServiceUrl() {
        return queryServiceUrl;
    }

    public void setQueryServiceUrl(final String value) {
        this.queryServiceUrl = value;
    }
}
