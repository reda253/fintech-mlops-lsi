package ma.fintech.risk.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import ma.fintech.risk.domain.Assessment;
import ma.fintech.risk.domain.Assessment.Subject;
import ma.fintech.risk.domain.DecisionReason;
import ma.fintech.risk.domain.RiskDecision;
import ma.fintech.risk.domain.UncertaintyLevel;
import ma.fintech.risk.repository.DecisionCounts;
import ma.fintech.risk.service.AssessmentService.Assessed;
import ma.fintech.risk.service.AssessmentService.Stats;

/** Bodies of contracts/risk-service.yaml. */
final class RiskDtos {

    /** contracts/common.yaml {@code Category}. */
    static final String CATEGORY = "entertainment|food_dining|gas_transport|grocery_net|grocery_pos|health_fitness"
            + "|home|kids_pets|misc_net|misc_pos|personal_care|shopping_net|shopping_pos|travel";

    private RiskDtos() {
    }

    /** {@code AssessRequest}: raw Sparkov fields, as transaction-service sends them. */
    record AssessRequest(
            @NotNull UUID transactionId,
            @NotBlank @Size(max = 64) String transNum,
            @NotNull UUID customerId,
            @NotNull LocalDateTime transDateTime,
            @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 2) BigDecimal amount,
            @NotNull @Pattern(regexp = CATEGORY) String category,
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double merchLat,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double merchLong) {

        Subject toSubject() {
            return new Subject(transactionId, transNum, customerId, transDateTime, amount, category, merchLat,
                    merchLong);
        }
    }

    /** {@code Stats}. Rates are fractions of {@code total}, 0 when it is 0. */
    record StatsResponse(Instant from, Instant to, long total, long approved, long review, long blocked,
                         double approvalRate, double reviewRate, double blockRate, long openReviews) {

        static StatsResponse of(Stats stats) {
            DecisionCounts c = stats.counts();
            return new StatsResponse(stats.from(), stats.to(), c.total(), c.approved(), c.review(), c.blocked(),
                    stats.rate(c.approved()), stats.rate(c.review()), stats.rate(c.blocked()), stats.openReviews());
        }
    }

    /** {@code Assessment}. ML fields are null when the model was not reached. */
    record AssessmentResponse(UUID id, UUID transactionId, RiskDecision decision, DecisionReason reason,
                              Double fraudProbability, List<Integer> predictionSet, Double uncertainty,
                              UncertaintyLevel uncertaintyLevel, Double alpha, String modelName,
                              String modelVersion, Double mlLatencyMs, UUID reviewId, Instant assessedAt) {

        static AssessmentResponse of(Assessed assessed) {
            return of(assessed.assessment(), assessed.reviewId());
        }

        static AssessmentResponse of(Assessment a, UUID reviewId) {
            return new AssessmentResponse(a.getId(), a.getTransactionId(), a.getDecision(), a.getReason(),
                    a.getFraudProbability(), a.getPredictionSet(), a.getUncertainty(), a.getUncertaintyLevel(),
                    a.getAlpha(), a.getModelName(), a.getModelVersion(), a.getMlLatencyMs(), reviewId,
                    a.getAssessedAt());
        }
    }
}
