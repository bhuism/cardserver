package nl.appsource.cardserver.cdc;

import nl.appsource.cardserver.events.RedisStreams;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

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
    private boolean leaderElectionEnabled = true;
    private String leaderLockKey = RedisStreams.CDC_LEADER_LOCK_KEY;
    private Duration leaderLeaseTtl = Duration.ofSeconds(15);
    private Duration leaderRenewInterval = Duration.ofSeconds(5);
    private boolean checkpointEnabled = true;
    private String checkpointKey = RedisStreams.CDC_DCP_CHECKPOINT_KEY;
    private Duration checkpointInterval = Duration.ofSeconds(5);
    private Duration checkpointTtl = Duration.ofDays(7);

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

    public boolean isLeaderElectionEnabled() {
        return leaderElectionEnabled;
    }

    public void setLeaderElectionEnabled(final boolean value) {
        this.leaderElectionEnabled = value;
    }

    public String getLeaderLockKey() {
        return leaderLockKey;
    }

    public void setLeaderLockKey(final String value) {
        this.leaderLockKey = value;
    }

    public Duration getLeaderLeaseTtl() {
        return leaderLeaseTtl;
    }

    public void setLeaderLeaseTtl(final Duration value) {
        this.leaderLeaseTtl = value;
    }

    public Duration getLeaderRenewInterval() {
        return leaderRenewInterval;
    }

    public void setLeaderRenewInterval(final Duration value) {
        this.leaderRenewInterval = value;
    }

    public boolean isCheckpointEnabled() {
        return checkpointEnabled;
    }

    public void setCheckpointEnabled(final boolean value) {
        this.checkpointEnabled = value;
    }

    public String getCheckpointKey() {
        return checkpointKey;
    }

    public void setCheckpointKey(final String value) {
        this.checkpointKey = value;
    }

    public Duration getCheckpointInterval() {
        return checkpointInterval;
    }

    public void setCheckpointInterval(final Duration value) {
        this.checkpointInterval = value;
    }

    public Duration getCheckpointTtl() {
        return checkpointTtl;
    }

    public void setCheckpointTtl(final Duration value) {
        this.checkpointTtl = value;
    }
}
