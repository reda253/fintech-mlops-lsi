package ma.fintech.transaction.api;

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
import ma.fintech.transaction.domain.DecisionReason;
import ma.fintech.transaction.domain.DecisionSource;
import ma.fintech.transaction.domain.RiskAssessment;
import ma.fintech.transaction.domain.RiskDecision;
import ma.fintech.transaction.domain.Transaction;
import ma.fintech.transaction.domain.TransactionStatus;
import ma.fintech.transaction.service.NewTransaction;
import ma.fintech.transaction.service.TransactionService;

/** Bodies of contracts/transaction-service.yaml. */
final class TransactionDtos {

    /** contracts/common.yaml {@code Category}. */
    static final String CATEGORY = "entertainment|food_dining|gas_transport|grocery_net|grocery_pos|health_fitness"
            + "|home|kids_pets|misc_net|misc_pos|personal_care|shopping_net|shopping_pos|travel";

    private TransactionDtos() {
    }

    /** Raw Sparkov fields. Features are computed by the model pipeline (D13), not here. */
    record CreateTransactionRequest(
            @NotBlank @Size(max = 64) String transNum,
            @NotNull @Pattern(regexp = "^[0-9]{11,19}$") String cardNumber,
            @NotNull LocalDateTime transDateTime,
            @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 10, fraction = 2) BigDecimal amount,
            @NotNull @Pattern(regexp = CATEGORY) String category,
            @NotBlank @Size(max = 128) String merchant,
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double merchLat,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double merchLong) {

        NewTransaction toCommand() {
            return new NewTransaction(transNum, cardNumber, transDateTime, amount, category, merchant, merchLat, merchLong);
        }

        /** The card number must never reach a log line, even through a validation message. */
        @Override
        public String toString() {
            return "CreateTransactionRequest[transNum=" + transNum + ", cardNumber=****]";
        }
    }

    record RiskSummary(RiskDecision decision, DecisionReason reason, Double fraudProbability,
                       List<Integer> predictionSet, Double uncertainty, String modelVersion, UUID reviewId) {

        static RiskSummary from(RiskAssessment risk) {
            return risk == null ? null : new RiskSummary(risk.decision(), risk.reason(), risk.fraudProbability(),
                    risk.predictionSet(), risk.uncertainty(), risk.modelVersion(), risk.reviewId());
        }
    }

    record TransactionResponse(UUID id, String transNum, UUID customerId, String cardLast4, String transDateTime,
                               BigDecimal amount, String category, String merchant, double merchLat, double merchLong,
                               TransactionStatus status, DecisionSource decisionSource, RiskSummary risk,
                               Instant createdAt, Instant updatedAt) {

        static TransactionResponse from(Transaction t) {
            return new TransactionResponse(t.getId(), t.getTransNum(), t.getCustomerId(), t.getCardLast4(),
                    TransactionService.TRANS_DATE_TIME.format(t.getTransDateTime()), t.getAmount(), t.getCategory(),
                    t.getMerchant(), t.getMerchLat(), t.getMerchLong(), t.getStatus(), t.getDecisionSource(),
                    RiskSummary.from(t.risk()), t.getCreatedAt(), t.getUpdatedAt());
        }
    }
}
