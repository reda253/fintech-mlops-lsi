package ma.fintech.notification.messaging;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import ma.fintech.common.events.EventEnvelope;
import ma.fintech.common.events.EventTypes;
import ma.fintech.common.events.Topology;
import ma.fintech.notification.api.NotificationResponse;
import ma.fintech.notification.domain.Notification;
import ma.fintech.notification.domain.NotificationType;
import ma.fintech.notification.repository.NotificationRepository;
import ma.fintech.notification.sse.SseHub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * {@code transaction.decided.*} through a real RabbitMQ (§3.4): stored once per event, re-broadcast on
 * the {@code notifications.live} fanout to every replica, malformed events dead-lettered.
 */
@SpringBootTest(properties = "spring.flyway.create-schemas=true")
@Import(AlertListenerTest.Containers.class)
@Testcontainers(disabledWithoutDocker = true)
class AlertListenerTest {

    private static final Duration WAIT = Duration.ofSeconds(15);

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
    @Autowired AmqpAdmin admin;
    @Autowired NotificationRepository notifications;
    @Autowired JdbcTemplate jdbc;
    @Autowired JsonMapper json;
    @MockitoSpyBean SseHub hub;
    @MockitoBean JwtDecoder jwtDecoder;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM processed_events");
        notifications.deleteAll();
        admin.purgeQueue(Topology.dlq(Topology.NOTIFICATION_ALERTS_QUEUE), false);
    }

    @Test
    void blockedEventIsStoredAndPushedToThisReplicasClients() {
        UUID transactionId = UUID.randomUUID();

        send(UUID.randomUUID(), EventTypes.TRANSACTION_BLOCKED, transactionId);

        await().atMost(WAIT).untilAsserted(() -> assertThat(notifications.findAll())
                .singleElement()
                .satisfies(n -> {
                    assertThat(n.getType()).isEqualTo(NotificationType.BLOCAGE);
                    assertThat(n.getTransactionId()).isEqualTo(transactionId);
                    assertThat(n.getMessage()).isEqualTo("Transaction 842.17 USD bloquée (probabilité de fraude 0.87)");
                }));
        verify(hub, timeout(WAIT.toMillis()))
                .broadcast(argThat(pushed -> pushed.transactionId().equals(transactionId)));
    }

    @Test
    void everyReplicaGetsTheLiveCopy() {
        // A second "replica": its own queue on the same fanout. Not auto-delete, so that it survives
        // the consumer that each receive() opens and cancels (durable: RabbitMQ 4 refuses transient
        // non-exclusive queues).
        Queue otherReplica = new Queue("test.other-replica." + UUID.randomUUID(), true, false, false);
        admin.declareQueue(otherReplica);
        admin.declareBinding(BindingBuilder.bind(otherReplica).to(new FanoutExchange(Topology.NOTIFICATIONS_LIVE_EXCHANGE)));
        UUID transactionId = UUID.randomUUID();

        send(UUID.randomUUID(), EventTypes.TRANSACTION_REVIEW, transactionId);

        Message live = rabbit.receive(otherReplica.getName(), WAIT.toMillis());
        assertThat(live).isNotNull();
        NotificationResponse pushed = json.readValue(live.getBody(), NotificationResponse.class);
        assertThat(pushed.type()).isEqualTo(NotificationType.REVUE);
        assertThat(pushed.transactionId()).isEqualTo(transactionId);
        assertThat(rabbit.receive(otherReplica.getName(), 500)).as("one live copy per replica").isNull();
        admin.deleteQueue(otherReplica.getName());
    }

    @Test
    void duplicateEventIsStoredAndPushedOnce() {
        UUID eventId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();

        send(eventId, EventTypes.TRANSACTION_BLOCKED, transactionId);
        send(eventId, EventTypes.TRANSACTION_BLOCKED, transactionId);

        await().atMost(WAIT).untilAsserted(() ->
                assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_events", Long.class)).isEqualTo(1));
        await().pollDelay(Duration.ofSeconds(1)).atMost(WAIT).untilAsserted(() ->
                assertThat(notifications.count()).isEqualTo(1));
        verify(hub, timeout(WAIT.toMillis()).times(1))
                .broadcast(argThat(pushed -> pushed.transactionId().equals(transactionId)));
    }

    @Test
    void approvedEventsNeverReachTheService() {
        send(UUID.randomUUID(), EventTypes.TRANSACTION_APPROVED, UUID.randomUUID());
        UUID marker = UUID.randomUUID();
        send(UUID.randomUUID(), EventTypes.TRANSACTION_REVIEW, marker);

        await().atMost(WAIT).untilAsserted(() -> assertThat(notifications.findAll())
                .extracting(Notification::getTransactionId).containsExactly(marker));
    }

    @Test
    void eventWithoutTransactionIdGoesToTheDlq() {
        EventEnvelope malformed = new EventEnvelope(UUID.randomUUID(), EventTypes.TRANSACTION_BLOCKED, 1, Instant.now(),
                null, "transaction-service", "system", json.readTree("{\"amount\":1}"));
        rabbit.convertAndSend(Topology.EVENTS_EXCHANGE, EventTypes.TRANSACTION_BLOCKED, malformed);

        Message dead = rabbit.receive(Topology.dlq(Topology.NOTIFICATION_ALERTS_QUEUE), WAIT.toMillis());
        assertThat(dead).isNotNull();
        assertThat(notifications.count()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_events", Long.class))
                .as("rolled back with the failed action").isZero();
    }

    private void send(UUID eventId, String type, UUID transactionId) {
        EventEnvelope envelope = new EventEnvelope(eventId, type, 1, Instant.now(), UUID.randomUUID().toString(),
                "transaction-service", "system", json.readTree("""
                        {"transactionId":"%s","transNum":"tn","customerId":"%s","amount":842.17,
                         "category":"shopping_net","status":"BLOQUEE","decisionSource":"AUTO","decision":"BLOQUER",
                         "reason":"MODELE_CONFIANT","fraudProbability":0.87,"predictionSet":[1],
                         "uncertainty":0.56,"modelVersion":"fraud-detector:8","reviewId":null}"""
                        .formatted(transactionId, UUID.randomUUID())));
        rabbit.convertAndSend(Topology.EVENTS_EXCHANGE, type, envelope);
    }
}
