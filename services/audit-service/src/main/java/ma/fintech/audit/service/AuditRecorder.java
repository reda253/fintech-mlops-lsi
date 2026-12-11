package ma.fintech.audit.service;

import java.time.ZoneOffset;
import java.util.UUID;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import ma.fintech.audit.service.AuditEntityMapper.Entity;
import ma.fintech.common.events.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes one event into {@code audit_events}, once (§3.4, D35, D65).
 * <p>
 * Idempotency is the unique {@code event_id} plus {@code ON CONFLICT DO NOTHING}: a redelivered event
 * inserts nothing, in one statement, with no {@code processed_events} table. This is also the only
 * statement the service ever writes, and {@code audit_user} could not run an UPDATE or DELETE anyway.
 */
@Service
public class AuditRecorder {

    private static final Logger log = LoggerFactory.getLogger(AuditRecorder.class);
    static final String UNKNOWN_PRODUCER = "unknown";

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final MeterRegistry meters;
    private final Counter duplicates;

    public AuditRecorder(JdbcClient jdbc, JsonMapper json, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.json = json;
        this.meters = meters;
        this.duplicates = Counter.builder("audit.events.duplicates")
                .description("Redelivered events skipped by the unique event_id")
                .register(meters);
    }

    /**
     * @return {@code true} if the event was stored, {@code false} if it was already there
     * @throws IllegalArgumentException if the envelope lacks what makes it traceable (it then goes to
     *                                  {@code audit.all.dlq} after the retries)
     */
    public boolean record(EventEnvelope event) {
        requireTraceable(event);
        if (event.payload() == null || !event.payload().isObject()) {
            throw new IllegalArgumentException("Event " + event.eventId() + " has no JSON object payload");
        }
        Entity entity = AuditEntityMapper.entityOf(event.type(), event.payload());
        UUID correlationId = AuditEntityMapper.correlationId(event.correlationId());
        if (correlationId == null && event.correlationId() != null) {
            log.warn("Event {} has a correlation id that is not a UUID; stored without it", event.eventId());
        }

        int inserted = jdbc.sql("""
                        INSERT INTO audit_events (event_id, type, producer, entity_type, entity_id, actor,
                                                  model_version, correlation_id, payload, occurred_at)
                        VALUES (:eventId, :type, :producer, :entityType, :entityId, :actor,
                                :modelVersion, :correlationId, CAST(:payload AS jsonb), :occurredAt)
                        ON CONFLICT (event_id) DO NOTHING""")
                .param("eventId", event.eventId())
                .param("type", event.type())
                .param("producer", producer(event))
                .param("entityType", entity.type() == null ? null : entity.type().name())
                .param("entityId", entity.id())
                .param("actor", AuditEntityMapper.cut(event.actor()))
                .param("modelVersion", entity.modelVersion())
                .param("correlationId", correlationId)
                .param("payload", json.writeValueAsString(event.payload()))
                .param("occurredAt", event.occurredAt().atOffset(ZoneOffset.UTC))
                .update();

        if (inserted == 0) {
            duplicates.increment();
            log.debug("Event {} already audited, skipped", event.eventId());
            return false;
        }
        meters.counter("audit.events.stored", "type", event.type()).increment();
        return true;
    }

    private static void requireTraceable(EventEnvelope event) {
        if (event == null || event.eventId() == null || event.type() == null || event.type().isBlank()
                || event.occurredAt() == null) {
            throw new IllegalArgumentException("Event without eventId, type or occurredAt cannot be audited");
        }
        if (event.type().length() > AuditEntityMapper.COLUMN_LENGTH) {
            throw new IllegalArgumentException("Event type longer than 64 characters: " + event.eventId());
        }
    }

    /** The column is NOT NULL, but a trace without its producer is worth more than no trace. */
    private static String producer(EventEnvelope event) {
        String producer = event.producer() == null || event.producer().isBlank() ? UNKNOWN_PRODUCER : event.producer();
        return producer.length() > 32 ? producer.substring(0, 32) : producer;
    }
}
