package ma.fintech.risk.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import ma.fintech.risk.api.RiskDtos.AssessmentResponse;
import ma.fintech.risk.domain.Assessment;
import ma.fintech.risk.domain.FinalDecision;
import ma.fintech.risk.domain.Review;
import ma.fintech.risk.domain.ReviewStatus;
import ma.fintech.risk.service.ReviewService.ReviewView;

/** Review bodies of contracts/risk-service.yaml. */
final class ReviewDtos {

    private ReviewDtos() {
    }

    /** What the analyst may decide: {@code REVUE} is not a final decision, so it is a 400. */
    enum Verdict {
        APPROUVER(FinalDecision.APPROUVEE),
        BLOQUER(FinalDecision.BLOQUEE);

        final FinalDecision finalDecision;

        Verdict(FinalDecision finalDecision) {
            this.finalDecision = finalDecision;
        }
    }

    /** {@code ReviewDecisionRequest}. {@code version} is the one the analyst read. */
    record ReviewDecisionRequest(@NotNull Verdict decision,
                                 @Size(max = Review.MAX_COMMENT) String comment,
                                 @NotNull @PositiveOrZero Long version) {
    }

    /** {@code Review}. */
    record ReviewResponse(UUID id, UUID transactionId, ReviewStatus status, long version,
                          AssessmentResponse assessment, TransactionSnapshot transaction, String analyst,
                          FinalDecision finalDecision, String comment, Instant openedAt, Instant closedAt) {

        static ReviewResponse of(ReviewView view) {
            Review r = view.review();
            Assessment a = view.assessment();
            return new ReviewResponse(r.getId(), r.getTransactionId(), r.getStatus(), r.getVersion(),
                    AssessmentResponse.of(a, r.getId()), TransactionSnapshot.of(a), r.getAnalyst(),
                    r.getFinalDecision(), r.getComment(), r.getOpenedAt(), r.getClosedAt());
        }
    }

    /** The transaction as risk-service received it, shown to the analyst. */
    record TransactionSnapshot(String transNum, BigDecimal amount, String category, LocalDateTime transDateTime,
                               UUID customerId) {

        static TransactionSnapshot of(Assessment a) {
            return new TransactionSnapshot(a.getTransNum(), a.getAmount(), a.getCategory(), a.getTransDateTime(),
                    a.getCustomerId());
        }
    }
}
