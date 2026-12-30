package nl.appsource.cardserver.sse;

import nl.appsource.cardserver.events.RedisStreams;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "cardserver.sse")
public class SseStreamProperties {

    private String streamKey = RedisStreams.DOMAIN_EVENTS;
    private Duration pollInterval = Duration.ofMillis(250);
    private Duration blockTimeout = Duration.ofSeconds(2);
    private Duration heartbeatInterval = Duration.ofSeconds(5);
    private Duration jwtExpiryBuffer = Duration.ofSeconds(10);
    private int backpressureBufferSize = 256;
    private long batchSize = 100L;
    private String queryServiceUrl = "";
    private String sessionKeyPrefix = RedisStreams.SSE_SESSION_KEY_PREFIX;
    private String playerSessionsKeyPrefix = RedisStreams.SSE_PLAYER_SESSIONS_KEY_PREFIX;
    private String onlinePlayersKey = RedisStreams.SSE_ONLINE_PLAYERS_KEY;
    private String sessionLastEventKeyPrefix = RedisStreams.SSE_SESSION_LAST_EVENT_KEY_PREFIX;
    private Duration sessionTtl = Duration.ofMinutes(30);
    private Duration sessionDisconnectTtl = Duration.ofMinutes(5);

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

    public String getSessionKeyPrefix() {
        return sessionKeyPrefix;
    }

    public void setSessionKeyPrefix(final String value) {
        this.sessionKeyPrefix = value;
    }

    public String getPlayerSessionsKeyPrefix() {
        return playerSessionsKeyPrefix;
    }

    public void setPlayerSessionsKeyPrefix(final String value) {
        this.playerSessionsKeyPrefix = value;
    }

    public Duration getSessionTtl() {
        return sessionTtl;
    }

    public void setSessionTtl(final Duration value) {
        this.sessionTtl = value;
    }

    public Duration getSessionDisconnectTtl() {
        return sessionDisconnectTtl;
    }

    public void setSessionDisconnectTtl(final Duration value) {
        this.sessionDisconnectTtl = value;
    }

    public Duration getBlockTimeout() {
        return blockTimeout;
    }

    public void setBlockTimeout(final Duration value) {
        this.blockTimeout = value;
    }

    public String getOnlinePlayersKey() {
        return onlinePlayersKey;
    }

    public void setOnlinePlayersKey(final String value) {
        this.onlinePlayersKey = value;
    }

    public String getSessionLastEventKeyPrefix() {
        return sessionLastEventKeyPrefix;
    }

    public void setSessionLastEventKeyPrefix(final String value) {
        this.sessionLastEventKeyPrefix = value;
    }
}
