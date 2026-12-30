package nl.appsource.cardserver.events;

public final class RedisStreams {

    public static final String DOMAIN_EVENTS = "cardserver:domain-events";
    public static final String GAME_EVENTS = "cardserver:game-events";
    public static final String GAME_EVENTS_DLQ = "cardserver:game-events:dlq";
    public static final String DOMAIN_EVENTS_AIPLAYER_DLQ = "cardserver:domain-events:aiplayer-dlq";
    public static final String USER_SUBJECT_TO_ID_KEY = "cardserver:user-subject-to-id";
    public static final String SSE_SESSION_KEY_PREFIX = "cardserver:sse:sessions:";
    public static final String SSE_PLAYER_SESSIONS_KEY_PREFIX = "cardserver:sse:player-sessions:";
    public static final String SSE_ONLINE_PLAYERS_KEY = "cardserver:sse:online-players";
    public static final String SSE_SESSION_LAST_EVENT_KEY_PREFIX = "cardserver:sse:session-last-event:";
    public static final String CDC_LEADER_LOCK_KEY = "cardserver:cdc:leader";
    public static final String CDC_DCP_CHECKPOINT_KEY = "cardserver:cdc:dcp-checkpoint";

    public static final String FIELD_EVENT_ID = "eventId";
    public static final String FIELD_ENTITY_TYPE = "entityType";
    public static final String FIELD_ENTITY_ID = "entityId";
    public static final String FIELD_OPERATION = "operation";
    public static final String FIELD_VERSION = "version";
    public static final String FIELD_SCHEMA_VERSION = "schemaVersion";
    public static final String FIELD_PAYLOAD = "payload";
    public static final String FIELD_ERROR = "error";
    public static final String FIELD_ORIGINAL_RECORD_ID = "originalRecordId";

    public static final int CURRENT_SCHEMA_VERSION = 1;

    public static final String GAMEENGINE_GROUP = "gameengine-group";
    public static final String AIPLAYER_GROUP = "aiplayer-group";

    private RedisStreams() {
    }
}
