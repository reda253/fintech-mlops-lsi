package ma.fintech.notification.domain;

import ma.fintech.common.events.EventTypes;

/** Kinds of in-app notification (§3.4): one per {@code transaction.decided.*} event the service consumes. */
public enum NotificationType {
    BLOCAGE,
    REVUE;

    /**
     * @throws IllegalArgumentException for any event type this service does not turn into a notification
     */
    public static NotificationType fromEventType(String eventType) {
        if (EventTypes.TRANSACTION_BLOCKED.equals(eventType)) {
            return BLOCAGE;
        }
        if (EventTypes.TRANSACTION_REVIEW.equals(eventType)) {
            return REVUE;
        }
        throw new IllegalArgumentException("No notification for event type " + eventType);
    }
}
