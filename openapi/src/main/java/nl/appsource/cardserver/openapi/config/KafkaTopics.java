package nl.appsource.cardserver.openapi.config;

@Deprecated
public final class KafkaTopics {

    public static final String GAME_EVENTS_TOPIC = RedisTopics.GAME_EVENTS_TOPIC;
    public static final String SSE_TOPIC = RedisTopics.SSE_TOPIC;
    public static final String GAME_CHANGES = RedisTopics.GAME_CHANGES;

    private KafkaTopics() {
    }

}
