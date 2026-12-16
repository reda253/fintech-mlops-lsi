package ma.fintech.audit.api;

import java.time.Instant;
import java.util.UUID;

import ma.fintech.audit.domain.AuditEvent;
import ma.fintech.audit.domain.EntityType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code AuditEvent} of contracts/audit-service.yaml; {@code payload} is the raw event body as an object. */
public record AuditEventResponse(
        Long id,
        UUID eventId,
        String type,
        String producer,
        EntityType entityType,
        String entityId,
        String actor,
        String modelVersion,
        UUID correlationId,
        JsonNode payload,
        Instant occurredAt,
        Instant receivedAt) {

    static AuditEventResponse of(AuditEvent event, JsonMapper json) {
        return new AuditEventResponse(event.getId(), event.getEventId(), event.getType(), event.getProducer(),
                event.getEntityType(), event.getEntityId(), event.getActor(), event.getModelVersion(),
                event.getCorrelationId(), json.readTree(event.getPayload()), event.getOccurredAt(),
                event.getReceivedAt());
    }
}
