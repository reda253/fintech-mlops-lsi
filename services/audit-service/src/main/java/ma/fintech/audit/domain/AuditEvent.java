package ma.fintech.audit.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One audit trace, read-only on the Java side too ({@link Immutable}: Hibernate never issues an UPDATE
 * for it). Rows are only ever written by {@code AuditRecorder}'s {@code INSERT … ON CONFLICT}; the
 * database refuses UPDATE and DELETE to the runtime user anyway (D35).
 */
@Entity
@Immutable
@Table(name = "audit_events")
public class AuditEvent {

    @Id
    private Long id;

    @Column(name = "event_id")
    private UUID eventId;

    private String type;

    private String producer;

    @Enumerated(EnumType.STRING)
    @Column(name = "entity_type")
    private EntityType entityType;

    @Column(name = "entity_id")
    private String entityId;

    private String actor;

    @Column(name = "model_version")
    private String modelVersion;

    @Column(name = "correlation_id")
    private UUID correlationId;

    /** Raw JSONB, kept as its JSON text; the API turns it back into an object. */
    @JdbcTypeCode(SqlTypes.JSON)
    private String payload;

    @Column(name = "occurred_at")
    private Instant occurredAt;

    @Column(name = "received_at")
    private Instant receivedAt;

    protected AuditEvent() {
        // JPA
    }

    public Long getId() {
        return id;
    }

    public UUID getEventId() {
        return eventId;
    }

    public String getType() {
        return type;
    }

    public String getProducer() {
        return producer;
    }

    public EntityType getEntityType() {
        return entityType;
    }

    public String getEntityId() {
        return entityId;
    }

    public String getActor() {
        return actor;
    }

    public String getModelVersion() {
        return modelVersion;
    }

    public UUID getCorrelationId() {
        return correlationId;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }
}
