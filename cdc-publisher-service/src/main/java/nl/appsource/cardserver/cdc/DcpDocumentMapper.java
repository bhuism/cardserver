package nl.appsource.cardserver.cdc;

import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.BoomDto;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameDto;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.ScreenOrientation;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.contracts.model.Theme;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.events.EntityType;
import nl.appsource.cardserver.events.EventEnvelope;
import nl.appsource.cardserver.events.OperationType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Component
public class DcpDocumentMapper {

    private static final int MAX_TRACKED_DOCUMENT_TYPES = 50_000;

    private final JsonMapper jsonMapper;
    private final Map<String, EntityType> knownDocumentTypes = Collections.synchronizedMap(
        new LinkedHashMap<>(1024, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(final Map.Entry<String, EntityType> eldest) {
                return size() > MAX_TRACKED_DOCUMENT_TYPES;
            }
        }
    );

    public DcpDocumentMapper(final JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public Optional<EventEnvelope<?>> mapMutation(final String documentId, final long cas, final byte[] content) {
        if (content == null || content.length == 0) {
            return Optional.empty();
        }
        try {
            final JsonNode root = jsonMapper.readTree(content);
            final Optional<EntityType> entityTypeOpt = resolveEntityType(documentId, root);
            if (entityTypeOpt.isEmpty()) {
                return Optional.empty();
            }
            final EntityType entityType = entityTypeOpt.get();
            if (documentId != null) {
                knownDocumentTypes.put(documentId, entityType);
            }
            final Object payload = switch (entityType) {
                case GAME -> toGameDto(documentId, cas, root);
                case BOOM -> toBoomDto(documentId, cas, root);
                case USER -> toUserDto(documentId, cas, root);
                default -> null;
            };
            if (payload == null) {
                return Optional.empty();
            }
            return Optional.of(new EventEnvelope<>(
                UUID.randomUUID().toString(),
                entityType,
                documentId,
                OperationType.UPSERT,
                cas,
                payload
            ));
        } catch (final RuntimeException ex) {
            log.warn("Skipping non-domain or unparseable DCP mutation for document {}", documentId, ex);
            return Optional.empty();
        }
    }

    public Optional<EventEnvelope<Void>> mapDeletion(final String documentId, final long cas) {
        final EntityType trackedType = documentId == null ? null : knownDocumentTypes.remove(documentId);
        final Optional<EntityType> entityType = trackedType != null
            ? Optional.of(trackedType)
            : resolveEntityTypeById(documentId);
        return entityType.map(type -> new EventEnvelope<>(
            UUID.randomUUID().toString(),
            type,
            documentId,
            OperationType.DELETE,
            cas,
            null
        ));
    }

    private Optional<EntityType> resolveEntityType(final String documentId, final JsonNode root) {
        final JsonNode classNode = root.get("_class");
        if (classNode != null && classNode.isTextual()) {
            final String className = classNode.asText();
            if (className.endsWith(".Game")) {
                return Optional.of(EntityType.GAME);
            }
            if (className.endsWith(".Boom")) {
                return Optional.of(EntityType.BOOM);
            }
            if (className.endsWith(".User")) {
                return Optional.of(EntityType.USER);
            }
            return Optional.empty();
        }
        return resolveEntityTypeById(documentId);
    }

    private Optional<EntityType> resolveEntityTypeById(final String documentId) {
        if (documentId == null) {
            return Optional.empty();
        }
        if (documentId.startsWith("game")) {
            return Optional.of(EntityType.GAME);
        }
        if (documentId.startsWith("boom")) {
            return Optional.of(EntityType.BOOM);
        }
        if (documentId.startsWith("user")) {
            return Optional.of(EntityType.USER);
        }
        return Optional.empty();
    }

    private GameDto toGameDto(final String documentId, final long cas, final JsonNode root) {
        final List<String> players = readStringList(root.get("players"));
        final List<Card> turns = readCardList(root.get("turns"));
        final Map<Integer, Boolean> say = readSayMap(root.get("say"));
        final Map<Card, Integer> playerCard = readPlayerCardMap(root.get("playerCard"));
        final Set<Integer> roemGeklopt = readIntSet(root.get("roemGeklopt"));

        return new GameDto(
            documentId,
            cas,
            textOrNull(root, "creator"),
            players,
            intOrZero(root, "dealer"),
            root.hasNonNull("trump") ? Suit.valueOf(root.get("trump").asText()) : null,
            root.hasNonNull("gameVariant") ? GameVariant.fromValue(root.get("gameVariant").asText()) : GameVariant.ROTTERDAMS,
            root.hasNonNull("aiRisc") ? AiRisc.fromValue(root.get("aiRisc").asText()) : AiRisc.MEDIUM,
            textOrNull(root, "boomId"),
            intOrZero(root, "dealCounter"),
            boolOrFalse(root, "lastTrickOpen"),
            turns.size() >= 32,
            say,
            turns,
            playerCard,
            roemGeklopt,
            readInstant(root.get("created")),
            readInstant(root.get("updated"))
        );
    }

    private BoomDto toBoomDto(final String documentId, final long cas, final JsonNode root) {
        return new BoomDto(
            documentId,
            cas,
            textOrNull(root, "creator"),
            readStringList(root.get("players")),
            readStringList(root.get("games")),
            intOrZero(root, "dealer"),
            root.hasNonNull("gameVariant") ? GameVariant.fromValue(root.get("gameVariant").asText()) : GameVariant.ROTTERDAMS,
            root.hasNonNull("aiRisc") ? AiRisc.fromValue(root.get("aiRisc").asText()) : AiRisc.MEDIUM,
            readInstant(root.get("created")),
            readInstant(root.get("updated"))
        );
    }

    private UserDto toUserDto(final String documentId, final long cas, final JsonNode root) {
        return new UserDto(
            documentId,
            cas,
            textOrNull(root, "displayName"),
            textOrNull(root, "name"),
            textOrNull(root, "email"),
            textOrNull(root, "photoURL"),
            textOrNull(root, "providerId"),
            textOrNull(root, "subject"),
            boolOrFalse(root, "skipAnimation"),
            root.hasNonNull("gameVariant") ? GameVariant.fromValue(root.get("gameVariant").asText()) : GameVariant.ROTTERDAMS,
            root.hasNonNull("screenOrientation") ? ScreenOrientation.fromValue(root.get("screenOrientation").asText()) : ScreenOrientation.AUTO,
            root.hasNonNull("theme") ? Theme.fromValue(root.get("theme").asText()) : Theme.DARK,
            root.hasNonNull("aiRisc") ? AiRisc.fromValue(root.get("aiRisc").asText()) : AiRisc.MEDIUM,
            boolOrFalse(root, "autoKnock"),
            new LinkedHashSet<>(readStringList(root.get("invites"))),
            readInstant(root.get("lastLogin")),
            readInstant(root.get("created")),
            readInstant(root.get("updated"))
        );
    }

    private String textOrNull(final JsonNode root, final String field) {
        final JsonNode node = root.get(field);
        return (node != null && !node.isNull()) ? node.asText() : null;
    }

    private int intOrZero(final JsonNode root, final String field) {
        final JsonNode node = root.get(field);
        return (node != null && node.isNumber()) ? node.asInt() : 0;
    }

    private boolean boolOrFalse(final JsonNode root, final String field) {
        final JsonNode node = root.get(field);
        return node != null && node.asBoolean(false);
    }

    private Instant readInstant(final JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return Instant.ofEpochMilli(node.asLong());
        }
        if (node.isTextual() && !node.asText().isBlank()) {
            return Instant.parse(node.asText());
        }
        return null;
    }

    private List<String> readStringList(final JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        final List<String> result = new ArrayList<>();
        node.forEach(item -> {
            if (!item.isNull()) {
                result.add(item.asText());
            }
        });
        return result;
    }

    private List<Card> readCardList(final JsonNode node) {
        if (node == null || !node.isArray()) {
            return List.of();
        }
        final List<Card> result = new ArrayList<>();
        node.forEach(item -> {
            if (item.isTextual()) {
                result.add(Card.valueOf(item.asText()));
            }
        });
        return result;
    }

    private Map<Integer, Boolean> readSayMap(final JsonNode node) {
        if (node == null || !node.isObject()) {
            return Map.of();
        }
        final Map<Integer, Boolean> result = new LinkedHashMap<>();
        node.properties().forEach(entry -> result.put(Integer.parseInt(entry.getKey()), entry.getValue().asBoolean()));
        return result;
    }

    private Map<Card, Integer> readPlayerCardMap(final JsonNode node) {
        if (node == null || !node.isObject()) {
            return Map.of();
        }
        final Map<Card, Integer> result = new LinkedHashMap<>();
        node.properties().forEach(entry -> result.put(Card.valueOf(entry.getKey()), entry.getValue().asInt()));
        return result;
    }

    private Set<Integer> readIntSet(final JsonNode node) {
        if (node == null || !node.isArray()) {
            return Set.of();
        }
        final Set<Integer> result = new LinkedHashSet<>();
        node.forEach(item -> {
            if (item.isNumber()) {
                result.add(item.asInt());
            }
        });
        return result;
    }
}
