package ma.fintech.transaction.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import ma.fintech.common.events.EventTypes;
import ma.fintech.transaction.domain.DecisionReason;
import ma.fintech.transaction.domain.DecisionSource;
import ma.fintech.transaction.domain.RiskAssessment;
import ma.fintech.transaction.domain.RiskDecision;
import ma.fintech.transaction.domain.Transaction;
import ma.fintech.transaction.domain.TransactionStatus;

/** Payload of {@code transaction.decided.*} (contracts/events.md). */
public record DecidedEvent(UUID transactionId, String transNum, UUID customerId, BigDecimal amount, String category,
                           TransactionStatus status, DecisionSource decisionSource, RiskDecision decision,
                           DecisionReason reason, Double fraudProbability, List<Integer> predictionSet,
                           Double uncertainty, String modelVersion, UUID reviewId) {

    public static DecidedEvent of(Transaction tx) {
        RiskAssessment risk = tx.risk();
        if (risk == null) {
            throw new IllegalStateException("Transaction " + tx.getId() + " has no decision yet");
        }
        return new DecidedEvent(tx.getId(), tx.getTransNum(), tx.getCustomerId(), tx.getAmount(), tx.getCategory(),
                tx.getStatus(), tx.getDecisionSource(), risk.decision(), risk.reason(), risk.fraudProbability(),
                risk.predictionSet(), risk.uncertainty(), risk.modelVersion(), risk.reviewId());
    }

    /** Routing key for a status reached by the AUTO decision. */
    public static String typeFor(TransactionStatus status) {
        return switch (status) {
            case APPROUVEE -> EventTypes.TRANSACTION_APPROVED;
            case EN_REVUE -> EventTypes.TRANSACTION_REVIEW;
            case BLOQUEE -> EventTypes.TRANSACTION_BLOCKED;
            case EN_ATTENTE -> throw new IllegalArgumentException("EN_ATTENTE is not a decision");
        };
    }
}
