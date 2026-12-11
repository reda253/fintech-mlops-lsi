package ma.fintech.notification.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import ma.fintech.common.events.EventEnvelope;
import ma.fintech.common.events.EventTypes;
import ma.fintech.notification.domain.Notification;
import ma.fintech.notification.domain.NotificationType;
import ma.fintech.notification.repository.NotificationRepository;
import ma.fintech.notification.service.NotificationService.Decided;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class NotificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-20T14:03:12Z");

    private final NotificationRepository repository = mock(NotificationRepository.class);
    private final JsonMapper json = new JsonMapper();
    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService(repository, json, Clock.fixed(NOW, ZoneOffset.UTC));
        given(repository.save(any())).willAnswer(call -> call.getArgument(0));
    }

    @Test
    void blockedEventBecomesABlocageWithTheFraudProbability() {
        UUID eventId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();

        Notification n = service.store(event(eventId, EventTypes.TRANSACTION_BLOCKED, """
                {"transactionId":"%s","amount":842.17,"status":"BLOQUEE","decision":"BLOQUER",
                 "reason":"MODELE_CONFIANT","fraudProbability":0.8712,"predictionSet":[1]}""".formatted(transactionId)));

        assertThat(n.getType()).isEqualTo(NotificationType.BLOCAGE);
        assertThat(n.getSourceEventId()).isEqualTo(eventId);
        assertThat(n.getTransactionId()).isEqualTo(transactionId);
        assertThat(n.getAmount()).isEqualByComparingTo("842.17");
        assertThat(n.getReason()).isEqualTo("MODELE_CONFIANT");
        assertThat(n.getMessage()).isEqualTo("Transaction 842.17 USD bloquée (probabilité de fraude 0.87)");
        assertThat(n.isRead()).isFalse();
        assertThat(n.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void reviewEventBecomesARevueWithTheReason() {
        Notification n = service.store(event(UUID.randomUUID(), EventTypes.TRANSACTION_REVIEW, """
                {"transactionId":"%s","amount":320,"reason":"MODELE_INCERTAIN","fraudProbability":0.5}"""
                .formatted(UUID.randomUUID())));

        assertThat(n.getType()).isEqualTo(NotificationType.REVUE);
        assertThat(n.getMessage()).isEqualTo("Transaction 320.00 USD en revue (MODELE_INCERTAIN)");
    }

    @Test
    void blockedWithoutProbabilityFallsBackToTheReason() {
        assertThat(NotificationService.message(NotificationType.BLOCAGE,
                new Decided(UUID.randomUUID(), new BigDecimal("10.5"), "ML_INDISPONIBLE", null)))
                .isEqualTo("Transaction 10.50 USD bloquée (ML_INDISPONIBLE)");
        assertThat(NotificationService.message(NotificationType.REVUE, new Decided(UUID.randomUUID(), null, null, null)))
                .isEqualTo("Transaction en revue");
    }

    @Test
    void payloadWithoutTransactionIdIsRejected() {
        assertThatThrownBy(() -> service.store(event(UUID.randomUUID(), EventTypes.TRANSACTION_BLOCKED, "{\"amount\":1}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("without transactionId");
        verify(repository, never()).save(any());
    }

    @Test
    void approvedEventIsNotANotification() {
        assertThatThrownBy(() -> service.store(event(UUID.randomUUID(), EventTypes.TRANSACTION_APPROVED,
                "{\"transactionId\":\"%s\"}".formatted(UUID.randomUUID()))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void markReadIsIdempotentAndKeepsTheFirstReadTime() {
        Notification n = new Notification(UUID.randomUUID(), NotificationType.REVUE, UUID.randomUUID(),
                null, null, "m", NOW.minusSeconds(60));
        given(repository.findById(n.getId())).willReturn(Optional.of(n));

        service.markRead(n.getId());
        n.markRead(NOW.plusSeconds(60));

        assertThat(n.isRead()).isTrue();
        assertThat(n.getReadAt()).isEqualTo(NOW);
    }

    @Test
    void markReadOfUnknownIdIs404() {
        UUID id = UUID.randomUUID();
        given(repository.findById(id)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.markRead(id))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(404));
    }

    private EventEnvelope event(UUID eventId, String type, String payload) {
        return new EventEnvelope(eventId, type, 1, NOW, UUID.randomUUID().toString(), "transaction-service",
                "system", json.readTree(payload));
    }
}
