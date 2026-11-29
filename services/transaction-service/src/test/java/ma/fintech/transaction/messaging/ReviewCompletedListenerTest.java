package ma.fintech.transaction.messaging;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import ma.fintech.common.events.EventEnvelope;
import ma.fintech.common.events.EventTypes;
import ma.fintech.common.events.Topology;
import ma.fintech.transaction.domain.DecisionReason;
import ma.fintech.transaction.domain.DecisionSource;
import ma.fintech.transaction.domain.RiskAssessment;
import ma.fintech.transaction.domain.RiskDecision;
import ma.fintech.transaction.domain.Transaction;
import ma.fintech.transaction.domain.TransactionStatus;
import ma.fintech.transaction.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** {@code review.completed} through a real RabbitMQ: EN_REVUE → final status, source MANUELLE (§3.7). */
@SpringBootTest(properties = {
        "spring.flyway.create-schemas=true",
        "fintech.outbox.relay-interval-ms=3600000",
        "transaction.reevaluation.interval-ms=3600000"})
@Import(ReviewCompletedListenerTest.Containers.class)
@Testcontainers(disabledWithoutDocker = true)
class ReviewCompletedListenerTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:16-alpine");
        }

        @Bean
        @ServiceConnection
        RabbitMQContainer rabbit() {
            return new RabbitMQContainer("rabbitmq:4-management-alpine");
        }
    }

    @Autowired RabbitTemplate rabbit;
    @Autowired TransactionRepository transactions;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @MockitoBean JwtDecoder jwtDecoder;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM processed_events");
        transactions.deleteAll();
    }

    @Test
    void reviewMovesEnRevueToTheAnalystsDecision() {
        UUID id = inReview("tn-review");

        send(UUID.randomUUID(), id, "BLOQUEE");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            Transaction tx = transactions.findById(id).orElseThrow();
            assertThat(tx.getStatus()).isEqualTo(TransactionStatus.BLOQUEE);
            assertThat(tx.getDecisionSource()).isEqualTo(DecisionSource.MANUELLE);
        });
    }

    @Test
    void duplicateEventIsAppliedOnce() {
        UUID id = inReview("tn-dup");
        UUID eventId = UUID.randomUUID();

        send(eventId, id, "APPROUVEE");
        send(eventId, id, "BLOQUEE");   // same eventId: skipped even with another body

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_events", Long.class)).isEqualTo(1));
        // Give the duplicate time to arrive, then check it changed nothing.
        await().pollDelay(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(transactions.findById(id).orElseThrow().getStatus()).isEqualTo(TransactionStatus.APPROUVEE));
    }

    @Test
    void reviewOfAnAlreadyFinalTransactionChangesNothing() {
        UUID id = inReview("tn-final");
        send(UUID.randomUUID(), id, "APPROUVEE");
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(transactions.findById(id).orElseThrow().getStatus()).isEqualTo(TransactionStatus.APPROUVEE));

        send(UUID.randomUUID(), id, "BLOQUEE");

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_events", Long.class)).isEqualTo(2));
        assertThat(transactions.findById(id).orElseThrow().getStatus()).isEqualTo(TransactionStatus.APPROUVEE);
    }

    private UUID inReview(String transNum) {
        Transaction tx = Transaction.pending(transNum, UUID.randomUUID(), "1966", LocalDateTime.parse("2020-07-14T02:13:45"),
                new BigDecimal("320.00"), "shopping_net", "fraud_Kirlin", 33.98, -80.93, null);
        tx.applyAssessment(new RiskAssessment(RiskDecision.REVUE, DecisionReason.MODELE_INCERTAIN, 0.5, List.of(0, 1),
                0.6, "fraud-detector:8", UUID.randomUUID()));
        return transactions.save(tx).getId();
    }

    private void send(UUID eventId, UUID transactionId, String finalDecision) {
        EventEnvelope envelope = new EventEnvelope(eventId, EventTypes.REVIEW_COMPLETED, 1, Instant.now(),
                UUID.randomUUID().toString(), "risk-service", "analyste1", json.readTree("""
                        {"reviewId":"%s","transactionId":"%s","finalDecision":"%s","analyst":"analyste1",
                         "comment":"checked","modelVersion":"fraud-detector:8",
                         "openedAt":"2026-11-29T10:00:00Z","closedAt":"2026-11-29T10:05:00Z"}"""
                        .formatted(UUID.randomUUID(), transactionId, finalDecision)));
        rabbit.convertAndSend(Topology.EVENTS_EXCHANGE, EventTypes.REVIEW_COMPLETED, envelope);
    }
}
