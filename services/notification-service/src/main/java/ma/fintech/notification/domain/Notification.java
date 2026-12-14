package ma.fintech.notification.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One in-app notification, created once per consumed event ({@code source_event_id} is unique) and
 * marked read by an analyst or admin. The read flag is shared by every user (§3.4, no per-user state).
 */
@Entity
@Table(name = "notifications")
public class Notification {

    public static final int MAX_MESSAGE = 500;

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false, unique = true)
    private UUID sourceEventId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 8)
    private NotificationType type;

    @Column(nullable = false, updatable = false)
    private UUID transactionId;

    @Column(precision = 12, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(length = 24, updatable = false)
    private String reason;

    @Column(nullable = false, updatable = false, length = MAX_MESSAGE)
    private String message;

    @Column(nullable = false)
    private boolean read;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant readAt;

    protected Notification() {
    }

    public Notification(UUID sourceEventId, NotificationType type, UUID transactionId, BigDecimal amount,
                        String reason, String message, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.sourceEventId = sourceEventId;
        this.type = type;
        this.transactionId = transactionId;
        this.amount = amount;
        this.reason = reason;
        this.message = message.length() > MAX_MESSAGE ? message.substring(0, MAX_MESSAGE) : message;
        this.createdAt = createdAt;
    }

    /** Idempotent: a second call keeps the first {@code readAt}. */
    public void markRead(Instant now) {
        if (!read) {
            read = true;
            readAt = now;
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getSourceEventId() {
        return sourceEventId;
    }

    public NotificationType getType() {
        return type;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getReason() {
        return reason;
    }

    public String getMessage() {
        return message;
    }

    public boolean isRead() {
        return read;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getReadAt() {
        return readAt;
    }
}
