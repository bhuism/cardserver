package nl.appsource.cardserver.events;

import nl.appsource.cardserver.contracts.model.GameEventCommand;
import org.springframework.data.redis.connection.stream.MapRecord;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Objects;

public class GameEventCommandCodec {

    private final JsonMapper jsonMapper;

    public GameEventCommandCodec(final JsonMapper jsonMapper) {
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
    }

    public Map<String, String> toStreamFields(final GameEventCommand command) {
        return Map.of(
            RedisStreams.FIELD_ENTITY_ID, command.gameId(),
            RedisStreams.FIELD_PAYLOAD, jsonMapper.writeValueAsString(command)
        );
    }

    public GameEventCommand fromStreamRecord(final MapRecord<String, String, String> record) {
        return fromStreamFields(record.getValue());
    }

    public GameEventCommand fromStreamFields(final Map<String, String> fields) {
        final String payload = fields.get(RedisStreams.FIELD_PAYLOAD);
        if (payload == null || payload.isBlank()) {
            throw new IllegalArgumentException("Missing payload field in Redis stream record");
        }
        return jsonMapper.readValue(payload, GameEventCommand.class);
    }
}
