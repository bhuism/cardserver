package nl.appsource.cardserver.cdc;

import nl.appsource.cardserver.events.RedisStreams;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "cardserver.cdc")
public class CdcProperties {

    private boolean enabled = true;
    private String seedNodes = "localhost";
    private String bucket = "cardserver";
    private String username = "Administrator";
    private String password = "password";
    private String streamKey = RedisStreams.DOMAIN_EVENTS;
    private long maxStreamLength = 10_000L;
    private boolean emitResyncOnStartup = true;
    private int flowControlBufferSize = 10 * 1024 * 1024;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(final boolean value) {
        this.enabled = value;
    }

    public String getSeedNodes() {
        return seedNodes;
    }

    public void setSeedNodes(final String value) {
        this.seedNodes = value;
    }

    public String getBucket() {
        return bucket;
    }

    public void setBucket(final String value) {
        this.bucket = value;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(final String value) {
        this.username = value;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(final String value) {
        this.password = value;
    }

    public String getStreamKey() {
        return streamKey;
    }

    public void setStreamKey(final String value) {
        this.streamKey = value;
    }

    public long getMaxStreamLength() {
        return maxStreamLength;
    }

    public void setMaxStreamLength(final long value) {
        this.maxStreamLength = value;
    }

    public boolean isEmitResyncOnStartup() {
        return emitResyncOnStartup;
    }

    public void setEmitResyncOnStartup(final boolean value) {
        this.emitResyncOnStartup = value;
    }

    public int getFlowControlBufferSize() {
        return flowControlBufferSize;
    }

    public void setFlowControlBufferSize(final int value) {
        this.flowControlBufferSize = value;
    }

    public int getFlowControlBufferBytes() {
        return flowControlBufferSize;
    }

    public void setFlowControlBufferBytes(final int value) {
        this.flowControlBufferSize = value;
    }
}
