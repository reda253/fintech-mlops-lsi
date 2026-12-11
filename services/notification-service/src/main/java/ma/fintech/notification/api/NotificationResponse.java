package ma.fintech.notification.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import ma.fintech.notification.domain.Notification;
import ma.fintech.notification.domain.NotificationType;

/**
 * {@code Notification} schema of contracts/notification-service.yaml. Also the body re-broadcast on
 * {@code notifications.live} and the {@code data} of each SSE {@code notification} event.
 */
public record NotificationResponse(
        UUID id,
        NotificationType type,
        UUID transactionId,
        BigDecimal amount,
        String reason,
        String message,
        boolean read,
        Instant createdAt) {

    public static NotificationResponse of(Notification n) {
        return new NotificationResponse(n.getId(), n.getType(), n.getTransactionId(), n.getAmount(),
                n.getReason(), n.getMessage(), n.isRead(), n.getCreatedAt());
    }
}
