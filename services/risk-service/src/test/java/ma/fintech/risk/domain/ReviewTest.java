package ma.fintech.risk.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import ma.fintech.risk.domain.Assessment.Subject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewTest {

    private static final Instant OPENED = Instant.parse("2026-11-20T14:03:12Z");
    private static final Instant CLOSED = Instant.parse("2026-11-20T14:09:40Z");

    @Test
    void opensForTheAssessment() {
        Assessment assessment = assessment(null);
        Review review = Review.openFor(assessment);

        assertThat(review.isOpen()).isTrue();
        assertThat(review.getStatus()).isEqualTo(ReviewStatus.OUVERTE);
        assertThat(review.getAssessmentId()).isEqualTo(assessment.getId());
        assertThat(review.getTransactionId()).isEqualTo(assessment.getTransactionId());
        assertThat(review.getOpenedAt()).isEqualTo(OPENED);
        assertThat(review.getClosedAt()).isNull();
    }

    @Test
    void decideClosesTheReview() {
        Review review = Review.openFor(assessment(null));

        review.decide(FinalDecision.BLOQUEE, "analyste1", "Montant atypique", CLOSED);

        assertThat(review.isOpen()).isFalse();
        assertThat(review.getStatus()).isEqualTo(ReviewStatus.TRAITEE);
        assertThat(review.getFinalDecision()).isEqualTo(FinalDecision.BLOQUEE);
        assertThat(review.getAnalyst()).isEqualTo("analyste1");
        assertThat(review.getComment()).isEqualTo("Montant atypique");
        assertThat(review.getClosedAt()).isEqualTo(CLOSED);
    }

    @Test
    void aDecidedReviewCannotBeDecidedAgain() {
        Review review = Review.openFor(assessment(null));
        review.decide(FinalDecision.APPROUVEE, "analyste1", null, CLOSED);

        assertThatThrownBy(() -> review.decide(FinalDecision.BLOQUEE, "analyste2", null, CLOSED))
                .isInstanceOf(IllegalStateException.class);
        assertThat(review.getFinalDecision()).isEqualTo(FinalDecision.APPROUVEE);
        assertThat(review.getAnalyst()).isEqualTo("analyste1");
    }

    @Test
    void modelLabelJoinsNameAndVersion() {
        Prediction prediction = new Prediction(0.45, List.of(0, 1), 0.85, UncertaintyLevel.ELEVEE, 0.02,
                "fraud-detector", "8", 2.5);

        assertThat(assessment(prediction).modelLabel()).isEqualTo("fraud-detector:8");
        assertThat(assessment(null).modelLabel()).isNull();
    }

    @Test
    void assessmentKeepsTheTransactionSnapshot() {
        Assessment assessment = assessment(null);

        assertThat(assessment.getTransNum()).startsWith("tn-");
        assertThat(assessment.getAmount()).isEqualByComparingTo("300.00");
        assertThat(assessment.getCategory()).isEqualTo("shopping_net");
        assertThat(assessment.getTransDateTime()).isEqualTo(LocalDateTime.parse("2020-07-14T02:13:45"));
        assertThat(assessment.getCustomerId()).isNotNull();
    }

    private static Assessment assessment(Prediction prediction) {
        UUID transaction = UUID.randomUUID();
        Subject subject = new Subject(transaction, "tn-" + transaction, UUID.randomUUID(),
                LocalDateTime.parse("2020-07-14T02:13:45"), new BigDecimal("300.00"), "shopping_net", 36.0, -82.0);
        PolicyOutcome outcome = prediction == null ? DecisionPolicy.ML_UNAVAILABLE
                : DecisionPolicy.decide(prediction.predictionSet());
        return new Assessment(subject, outcome, prediction, OPENED);
    }
}
