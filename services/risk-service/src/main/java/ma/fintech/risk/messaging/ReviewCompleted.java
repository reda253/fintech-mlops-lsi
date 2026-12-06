package ma.fintech.risk.messaging;

import java.time.Instant;
import java.util.UUID;

import ma.fintech.risk.domain.Assessment;
import ma.fintech.risk.domain.FinalDecision;
import ma.fintech.risk.domain.Review;

/**
 * Payload of {@code review.completed} (contracts/events.md). Consumed by transaction-service (final
 * status, source MANUELLE) and audit-service.
 *
 * @param modelVersion {@code name:version} of the model that sent the case to review (D57), null when
 *                     the model was not reached
 */
public record ReviewCompleted(UUID reviewId, UUID transactionId, FinalDecision finalDecision, String analyst,
                              String comment, String modelVersion, Instant openedAt, Instant closedAt) {

    public static ReviewCompleted of(Review review, Assessment assessment) {
        return new ReviewCompleted(review.getId(), review.getTransactionId(), review.getFinalDecision(),
                review.getAnalyst(), review.getComment(), assessment.modelLabel(), review.getOpenedAt(),
                review.getClosedAt());
    }
}
