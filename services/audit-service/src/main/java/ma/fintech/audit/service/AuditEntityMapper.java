package ma.fintech.audit.service;

import java.util.UUID;

import ma.fintech.audit.domain.EntityType;
import ma.fintech.common.events.EventTypes;
import tools.jackson.databind.JsonNode;

/**
 * Pure mapping from an event to the indexed columns of {@code audit_events} (D65). The raw payload is
 * always stored as well, so nothing is lost when a type is unknown or a field is missing.
 */
public final class AuditEntityMapper {

    /** Length of every VARCHAR(64) column of audit_events. */
    static final int COLUMN_LENGTH = 64;

    private static final String TRANSACTION_DECIDED = "transaction.decided.";
    private static final String AUTH_LOGIN = "auth.login.";

    /** The entity an event is about; every field may be {@code null}. */
    public record Entity(EntityType type, String id, String modelVersion) {
        static final Entity NONE = new Entity(null, null, null);
    }

    private AuditEntityMapper() {
    }

    public static Entity entityOf(String type, JsonNode payload) {
        if (type == null) {
            return Entity.NONE;
        }
        if (type.startsWith(TRANSACTION_DECIDED)) {
            return new Entity(EntityType.TRANSACTION, field(payload, "transactionId"), field(payload, "modelVersion"));
        }
        if (type.equals(EventTypes.REVIEW_COMPLETED)) {
            return new Entity(EntityType.REVIEW, field(payload, "reviewId"), field(payload, "modelVersion"));
        }
        if (type.startsWith(AUTH_LOGIN)) {
            return new Entity(EntityType.USER, field(payload, "userId"), null);
        }
        return Entity.NONE;
    }

    /** The envelope's correlation id, or {@code null} when absent or not a UUID (never fails the event). */
    public static UUID correlationId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            UUID parsed = UUID.fromString(raw.trim());
            // UUID.fromString accepts shortened forms such as "1-2-3-4-5"; keep only the canonical one.
            return parsed.toString().equalsIgnoreCase(raw.trim()) ? parsed : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Cuts a value to the column length, so a long value never sends the event to the DLQ. */
    public static String cut(String value) {
        return value == null || value.length() <= COLUMN_LENGTH ? value : value.substring(0, COLUMN_LENGTH);
    }

    private static String field(JsonNode payload, String name) {
        if (payload == null) {
            return null;
        }
        JsonNode node = payload.get(name);
        return node == null || node.isNull() || !node.isValueNode() ? null : cut(node.asString());
    }
}
