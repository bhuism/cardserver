package nl.appsource.cardserver.events;

import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.OnlineUsersDto;
import nl.appsource.cardserver.contracts.model.PresenceDto;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public class EventEnvelopeCodec {

    private final JsonMapper jsonMapper;

    public EventEnvelopeCodec(final JsonMapper jsonMapper) {
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
    }

    public Map<String, String> toStreamFields(final EventEnvelope<?> envelope) {
        final Map<String, String> fields = new LinkedHashMap<>();
        fields.put(RedisStreams.FIELD_SCHEMA_VERSION, Integer.toString(RedisStreams.CURRENT_SCHEMA_VERSION));
        if (envelope.eventId() != null) {
            fields.put(RedisStreams.FIELD_EVENT_ID, envelope.eventId());
        }
        if (envelope.entityType() != null) {
            fields.put(RedisStreams.FIELD_ENTITY_TYPE, envelope.entityType().name());
        }
        if (envelope.entityId() != null) {
            fields.put(RedisStreams.FIELD_ENTITY_ID, envelope.entityId());
        }
        fields.put(RedisStreams.FIELD_OPERATION, envelope.operation().name());
        fields.put(RedisStreams.FIELD_VERSION, Long.toString(envelope.version()));
        if (envelope.payload() != null) {
            fields.put(RedisStreams.FIELD_PAYLOAD, jsonMapper.writeValueAsString(envelope.payload()));
        }
        return fields;
    }

    public EventEnvelope<?> fromStreamFields(final String streamId, final Map<String, String> fields) {
        final String eventId = streamId != null ? streamId : fields.get(RedisStreams.FIELD_EVENT_ID);
        final EntityType entityType = parseEntityType(fields.get(RedisStreams.FIELD_ENTITY_TYPE));
        final String entityId = fields.get(RedisStreams.FIELD_ENTITY_ID);
        final String operationRaw = fields.get(RedisStreams.FIELD_OPERATION);
        if (operationRaw == null || operationRaw.isBlank()) {
            throw new IllegalArgumentException("Missing operation field in event stream record");
        }
        final OperationType operation = OperationType.valueOf(operationRaw);
        final String versionRaw = fields.get(RedisStreams.FIELD_VERSION);
        final long version = versionRaw != null && !versionRaw.isBlank() ? Long.parseLong(versionRaw) : 0L;
        final String payloadJson = fields.get(RedisStreams.FIELD_PAYLOAD);

        final Object payload = deserializePayload(entityType, operation, payloadJson);
        return new EventEnvelope<>(eventId, entityType, entityId, operation, version, payload);
    }

    public String toJson(final EventEnvelope<?> envelope) {
        return jsonMapper.writeValueAsString(envelope);
    }

    public EventEnvelope<?> fromJson(final String json) {
        final JsonNode root = jsonMapper.readTree(json);
        final String eventId = root.hasNonNull("eventId") ? root.get("eventId").asText() : null;
        final EntityType entityType = root.hasNonNull("entityType")
            ? parseEntityType(root.get("entityType").asText())
            : null;
        final String entityId = root.hasNonNull("entityId") ? root.get("entityId").asText() : null;
        final OperationType operation = OperationType.valueOf(root.get("operation").asText());
        final long version = root.hasNonNull("version") ? root.get("version").asLong() : 0L;
        final JsonNode payloadNode = root.get("payload");
        final Object payload = (payloadNode == null || payloadNode.isNull())
            ? null
            : deserializePayload(entityType, operation, jsonMapper.writeValueAsString(payloadNode));
        return new EventEnvelope<>(eventId, entityType, entityId, operation, version, payload);
    }

    private EntityType parseEntityType(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return EntityType.valueOf(raw);
        } catch (final IllegalArgumentException ex) {
            return null;
        }
    }

    private Object deserializePayload(final EntityType entityType, final OperationType operation, final String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank()
            || operation == OperationType.DELETE
            || operation == OperationType.RESYNC
            || operation == OperationType.HEARTBEAT
            || entityType == null) {
            return null;
        }
        return switch (entityType) {
            case GAME -> jsonMapper.readValue(payloadJson, GameDto.class);
            case BOOM -> jsonMapper.readValue(payloadJson, BoomDto.class);
            case USER -> jsonMapper.readValue(payloadJson, UserDto.class);
            case MESSAGE -> jsonMapper.readValue(payloadJson, UserMessageDto.class);
            case PRESENCE -> jsonMapper.readValue(payloadJson, PresenceDto.class);
            case ONLINE_USERS -> jsonMapper.readValue(payloadJson, OnlineUsersDto.class);
        };
    }
}
