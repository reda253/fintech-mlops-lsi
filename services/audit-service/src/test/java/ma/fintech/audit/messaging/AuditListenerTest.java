package ma.fintech.audit.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import io.micrometer.core.instrument.MeterRegistry;
import ma.fintech.audit.AuditIntegrationTest;
import ma.fintech.common.events.EventEnvelope;
import ma.fintech.common.events.EventTypes;
import ma.fintech.common.events.Topology;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Every event published on {@code fintech.events} lands in {@code audit_events} once, through a real
 * RabbitMQ and the real {@code audit.all} queue ({@code #} binding), with its entity mapped (D65).
 */
class AuditListenerTest extends AuditIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(15);
    private static final Instant OCCURRED = Instant.parse("2026-11-20T14:03:12Z");

    @Autowired RabbitTemplate rabbit;
    @Autowired AmqpAdmin admin;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @Autowired MeterRegistry meters;

    @BeforeEach
    void clean() throws Exception {
        truncateAsSuperuser();
        admin.purgeQueue(Topology.dlq(Topology.AUDIT_QUEUE), false);
    }

    @Test
    void blockedTransactionIsStoredWithItsEntityModelAndPayload() {
        UUID eventId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();

        publish(new EventEnvelope(eventId, EventTypes.TRANSACTION_BLOCKED, 1, OCCURRED, correlationId.toString(),
                "transaction-service", "system", json.readTree("""
                        {"transactionId": "%s", "amount": 842.17, "status": "BLOQUEE",
                         "fraudProbability": 0.87, "modelVersion": "fraud-detector:8", "reviewId": null}
                        """.formatted(transactionId))));

        Map<String, Object> row = awaitRow(eventId);
        assertThat(row).containsEntry("type", EventTypes.TRANSACTION_BLOCKED)
                .containsEntry("producer", "transaction-service")
                .containsEntry("entity_type", "TRANSACTION")
                .containsEntry("entity_id", transactionId.toString())
                .containsEntry("actor", "system")
                .containsEntry("model_version", "fraud-detector:8")
                .containsEntry("correlation_id", correlationId)
                .containsEntry("occurred", OCCURRED.toString());
        assertThat(json.readTree((String) row.get("payload")).get("amount").asDouble()).isEqualTo(842.17);
        assertThat(row.get("received_at")).isNotNull();
    }

    @Test
    void reviewAndLoginEventsAreMappedToTheirEntity() {
        UUID review = UUID.randomUUID();
        UUID login = UUID.randomUUID();

        publish(envelope(review, EventTypes.REVIEW_COMPLETED, "analyste1",
                "{\"reviewId\": \"r-1\", \"transactionId\": \"t-1\", \"finalDecision\": \"BLOQUEE\"}"));
        publish(envelope(login, EventTypes.LOGIN_FAILED, "ghost",
                "{\"userId\": null, \"username\": \"ghost\", \"reason\": \"BAD_CREDENTIALS\"}"));

        assertThat(awaitRow(review)).containsEntry("entity_type", "REVIEW").containsEntry("entity_id", "r-1")
                .containsEntry("actor", "analyste1");
        assertThat(awaitRow(login)).containsEntry("entity_type", "USER").containsEntry("entity_id", null)
                .containsEntry("actor", "ghost");
    }

    @Test
    void unknownTypeAndBadCorrelationIdAreStillAudited() {
        UUID eventId = UUID.randomUUID();

        publish(new EventEnvelope(eventId, "customer.created", 1, OCCURRED, "not-a-uuid",
                null, "admin", json.readTree("{\"customerId\": \"c-1\"}")));

        assertThat(awaitRow(eventId)).containsEntry("entity_type", null)
                .containsEntry("correlation_id", null)
                .containsEntry("producer", "unknown");
    }

    @Test
    void redeliveredEventIsStoredOnce() {
        UUID eventId = UUID.randomUUID();
        double duplicatesBefore = meters.counter("audit.events.duplicates").count();
        EventEnvelope event = envelope(eventId, EventTypes.TRANSACTION_APPROVED, "system", "{\"transactionId\": \"t-2\"}");

        publish(event);
        publish(event);

        await().atMost(WAIT).untilAsserted(() ->
                assertThat(meters.counter("audit.events.duplicates").count()).isEqualTo(duplicatesBefore + 1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events WHERE event_id = ?", Long.class, eventId))
                .isEqualTo(1);
        assertThat(meters.counter("audit.events.stored", "type", EventTypes.TRANSACTION_APPROVED).count())
                .isPositive();
    }

    @Test
    void eventWithoutIdIsDeadLetteredAndNotStored() {
        Message malformed = MessageBuilder
                .withBody("""
                        {"type": "transaction.decided.blocked", "version": 1, "occurredAt": "2026-11-20T14:03:12Z",
                         "producer": "transaction-service", "actor": "system", "payload": {}}
                        """.getBytes(StandardCharsets.UTF_8))
                .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                .build();

        rabbit.send(Topology.EVENTS_EXCHANGE, EventTypes.TRANSACTION_BLOCKED, malformed);

        Message dead = rabbit.receive(Topology.dlq(Topology.AUDIT_QUEUE), WAIT.toMillis());
        assertThat(dead).as("after 3 attempts the event is in audit.all.dlq").isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class)).isZero();
    }

    private EventEnvelope envelope(UUID eventId, String type, String actor, String payload) {
        return new EventEnvelope(eventId, type, 1, OCCURRED, UUID.randomUUID().toString(), "test", actor,
                json.readTree(payload));
    }

    private void publish(EventEnvelope event) {
        rabbit.convertAndSend(Topology.EVENTS_EXCHANGE, event.type(), event);
    }

    private Map<String, Object> awaitRow(UUID eventId) {
        String sql = """
                SELECT type, producer, entity_type, entity_id, actor, model_version, correlation_id,
                       payload::text AS payload, to_char(occurred_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"') AS occurred,
                       received_at
                FROM audit_events WHERE event_id = ?""";
        return await().atMost(WAIT).until(() -> jdbc.queryForList(sql, eventId), rows -> rows.size() == 1).getFirst();
    }
}
