package ma.fintech.notification.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.Locale;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import ma.fintech.common.events.EventEnvelope;
import ma.fintech.notification.domain.Notification;
import ma.fintech.notification.domain.NotificationType;
import ma.fintech.notification.repository.NotificationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** Stores notifications from {@code transaction.decided.*} events and serves them to analysts (§3.4). */
@Service
public class NotificationService {

    private final NotificationRepository notifications;
    private final JsonMapper json;
    private final Clock clock;

    public NotificationService(NotificationRepository notifications, JsonMapper json, Clock clock) {
        this.notifications = notifications;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Builds and saves the notification for one event. Called inside the idempotent consumer's
     * transaction, so a duplicate event never gets here.
     *
     * @throws IllegalArgumentException if the event type is not handled or the payload has no
     *                                  {@code transactionId} (the message then goes to the DLQ)
     */
    @Transactional
    public Notification store(EventEnvelope event) {
        NotificationType type = NotificationType.fromEventType(event.type());
        Decided decided = event.payload() == null ? null : json.treeToValue(event.payload(), Decided.class);
        if (decided == null || decided.transactionId() == null) {
            throw new IllegalArgumentException(event.type() + " " + event.eventId() + " without transactionId");
        }
        Notification notification = new Notification(event.eventId(), type, decided.transactionId(),
                decided.amount(), decided.reason(), message(type, decided), clock.instant());
        return notifications.save(notification);
    }

    @Transactional(readOnly = true)
    public Page<Notification> list(boolean unreadOnly, NotificationType type, Pageable pageable) {
        return notifications.search(unreadOnly, type, pageable);
    }

    /** Idempotent: marking an already read notification changes nothing. */
    @Transactional
    public void markRead(UUID id) {
        notifications.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No notification " + id))
                .markRead(clock.instant());
    }

    /** e.g. {@code Transaction 842.17 USD bloquée (probabilité de fraude 0.87)}. */
    static String message(NotificationType type, Decided decided) {
        StringBuilder text = new StringBuilder("Transaction");
        if (decided.amount() != null) {
            text.append(' ').append(decided.amount().setScale(2, RoundingMode.HALF_UP).toPlainString())
                    .append(" USD");
        }
        text.append(type == NotificationType.BLOCAGE ? " bloquée" : " en revue");
        if (type == NotificationType.BLOCAGE && decided.fraudProbability() != null) {
            text.append(String.format(Locale.ROOT, " (probabilité de fraude %.2f)", decided.fraudProbability()));
        } else if (decided.reason() != null) {
            text.append(" (").append(decided.reason()).append(')');
        }
        return text.toString();
    }

    /** The fields of the {@code transaction.decided.*} payload this service uses (contracts/events.md). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Decided(UUID transactionId, BigDecimal amount, String reason, Double fraudProbability) {
    }
}
