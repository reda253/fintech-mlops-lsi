package ma.fintech.transaction.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Status transitions: each one applies only from its expected status, so nothing can overwrite a decision. */
class TransactionTest {

    private static final RiskAssessment APPROVE = new RiskAssessment(RiskDecision.APPROUVER,
            DecisionReason.MODELE_CONFIANT, 0.01, List.of(0), 0.1, "fraud-detector:8", null);
    private static final RiskAssessment REVIEW = new RiskAssessment(RiskDecision.REVUE,
            DecisionReason.MODELE_INCERTAIN, 0.5, List.of(0, 1), 0.6, "fraud-detector:8", UUID.randomUUID());

    @Test
    void newTransactionIsPendingWithNoDecision() {
        Transaction tx = pending();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(tx.getDecisionSource()).isNull();
        assertThat(tx.risk()).isNull();
    }

    @Test
    void eachRiskDecisionLeadsToItsStatus() {
        assertThat(RiskDecision.APPROUVER.status()).isEqualTo(TransactionStatus.APPROUVEE);
        assertThat(RiskDecision.REVUE.status()).isEqualTo(TransactionStatus.EN_REVUE);
        assertThat(RiskDecision.BLOQUER.status()).isEqualTo(TransactionStatus.BLOQUEE);
    }

    @Test
    void assessmentAppliesOnceAndIsKept() {
        Transaction tx = pending();
        assertThat(tx.applyAssessment(REVIEW)).isTrue();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.EN_REVUE);
        assertThat(tx.getDecisionSource()).isEqualTo(DecisionSource.AUTO);
        assertThat(tx.risk()).isEqualTo(REVIEW);

        // A late second assessment (job on another replica) changes nothing.
        assertThat(tx.applyAssessment(APPROVE)).isFalse();
        assertThat(tx.risk()).isEqualTo(REVIEW);
    }

    @Test
    void modelUnavailableKeepsNullModelFields() {
        Transaction tx = pending();
        tx.applyAssessment(new RiskAssessment(RiskDecision.REVUE, DecisionReason.ML_INDISPONIBLE,
                null, null, null, null, UUID.randomUUID()));
        assertThat(tx.risk().predictionSet()).isNull();
        assertThat(tx.risk().modelVersion()).isNull();
    }

    @Test
    void reviewOnlyClosesAnEnRevueTransaction() {
        Transaction tx = pending();
        assertThat(tx.applyReview(TransactionStatus.APPROUVEE)).isFalse();   // still EN_ATTENTE
        tx.applyAssessment(REVIEW);

        assertThat(tx.applyReview(TransactionStatus.BLOQUEE)).isTrue();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.BLOQUEE);
        assertThat(tx.getDecisionSource()).isEqualTo(DecisionSource.MANUELLE);
        assertThat(tx.applyReview(TransactionStatus.APPROUVEE)).isFalse();   // already final
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.BLOQUEE);
    }

    @Test
    void reviewCannotEndInANonFinalStatus() {
        Transaction tx = pending();
        tx.applyAssessment(REVIEW);
        assertThatThrownBy(() -> tx.applyReview(TransactionStatus.EN_ATTENTE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tx.applyReview(TransactionStatus.EN_REVUE)).isInstanceOf(IllegalArgumentException.class);
    }

    private static Transaction pending() {
        return Transaction.pending("tn-1", UUID.randomUUID(), "1966", LocalDateTime.parse("2020-07-14T02:13:45"),
                new BigDecimal("842.17"), "shopping_net", "fraud_Kirlin", 33.98, -80.93, null);
    }
}
