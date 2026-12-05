package ma.fintech.transaction.domain;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * What the transaction keeps from a risk-service assessment (contracts/transaction-service.yaml
 * {@code RiskSummary}). The model fields are {@code null} when the decision was made without the
 * model ({@code ML_INDISPONIBLE}).
 *
 * @param modelVersion "name:version", e.g. {@code fraud-detector:8} (D57)
 * @param reviewId     set when the decision is {@code REVUE}
 */
public record RiskAssessment(RiskDecision decision, DecisionReason reason, Double fraudProbability,
                             List<Integer> predictionSet, Double uncertainty, String modelVersion, UUID reviewId) {

    public RiskAssessment {
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(reason, "reason");
        predictionSet = predictionSet == null ? null : List.copyOf(predictionSet);
    }
}
