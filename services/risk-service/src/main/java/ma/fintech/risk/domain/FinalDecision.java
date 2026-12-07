package ma.fintech.risk.domain;

/**
 * An analyst's final decision on a review. Same names as transaction-service's final statuses, so
 * {@code review.completed} is read as is (contracts/events.md).
 */
public enum FinalDecision {
    APPROUVEE,
    BLOQUEE
}
