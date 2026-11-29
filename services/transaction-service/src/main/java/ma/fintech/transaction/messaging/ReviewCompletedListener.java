package ma.fintech.transaction.messaging;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import ma.fintech.common.events.EventEnvelope;
import ma.fintech.common.events.Topology;
import ma.fintech.common.messaging.IdempotentConsumer;
import ma.fintech.transaction.domain.TransactionStatus;
import ma.fintech.transaction.service.TransactionService;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code review.completed} (contracts/events.md): an analyst closed a review, the transaction goes
 * from {@code EN_REVUE} to {@code APPROUVEE} or {@code BLOQUEE} with source {@code MANUELLE}.
 * Duplicates are skipped by {@link IdempotentConsumer}; a payload that cannot be read throws, so the
 * message goes to {@code transaction.review-results.dlq} after the retries.
 */
@Component
class ReviewCompletedListener {

    private final IdempotentConsumer idempotentConsumer;
    private final TransactionService transactions;
    private final JsonMapper json;

    ReviewCompletedListener(IdempotentConsumer idempotentConsumer, TransactionService transactions, JsonMapper json) {
        this.idempotentConsumer = idempotentConsumer;
        this.transactions = transactions;
        this.json = json;
    }

    @RabbitListener(queues = Topology.TRANSACTION_REVIEW_RESULTS_QUEUE)
    void onReviewCompleted(EventEnvelope event) {
        idempotentConsumer.handle(event, e -> {
            ReviewCompleted review = json.treeToValue(e.payload(), ReviewCompleted.class);
            if (review.transactionId() == null || review.finalDecision() == null) {
                throw new IllegalArgumentException("review.completed " + e.eventId() + " without transactionId or finalDecision");
            }
            transactions.applyReview(review.transactionId(), review.finalDecision());
        });
    }

    /** The fields of the {@code review.completed} payload that transaction-service uses. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ReviewCompleted(UUID reviewId, UUID transactionId, TransactionStatus finalDecision, String analyst) {
    }
}
