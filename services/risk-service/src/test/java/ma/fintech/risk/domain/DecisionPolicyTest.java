package ma.fintech.risk.domain;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DecisionPolicyTest {

    @Test
    void approveWhenOnlyLegitimateIsPlausible() {
        assertThat(DecisionPolicy.decide(List.of(0)))
                .isEqualTo(new PolicyOutcome(RiskDecision.APPROUVER, DecisionReason.MODELE_CONFIANT));
    }

    @Test
    void blockWhenOnlyFraudIsPlausible() {
        assertThat(DecisionPolicy.decide(List.of(1)))
                .isEqualTo(new PolicyOutcome(RiskDecision.BLOQUER, DecisionReason.MODELE_CONFIANT));
    }

    @Test
    void reviewWhenBothClassesArePlausible() {
        PolicyOutcome outcome = DecisionPolicy.decide(List.of(0, 1));
        assertThat(outcome).isEqualTo(new PolicyOutcome(RiskDecision.REVUE, DecisionReason.MODELE_INCERTAIN));
        assertThat(outcome.needsReview()).isTrue();
        assertThat(DecisionPolicy.decide(List.of(1, 0))).isEqualTo(outcome);
    }

    @Test
    void reviewWhenSetIsEmpty() {
        assertThat(DecisionPolicy.decide(List.of()))
                .isEqualTo(new PolicyOutcome(RiskDecision.REVUE, DecisionReason.MODELE_INCERTAIN));
    }

    @Test
    void neverApprovesWithoutAUsableAnswer() {
        assertThat(DecisionPolicy.decide(null)).isEqualTo(DecisionPolicy.ML_UNAVAILABLE);
        assertThat(DecisionPolicy.decide(List.of(2))).isEqualTo(DecisionPolicy.ML_UNAVAILABLE);
        assertThat(DecisionPolicy.decide(List.of(0, 0))).isEqualTo(DecisionPolicy.ML_UNAVAILABLE);
        assertThat(DecisionPolicy.decide(List.of(0, 1, 1))).isEqualTo(DecisionPolicy.ML_UNAVAILABLE);
        assertThat(DecisionPolicy.decide(Arrays.asList(0, null))).isEqualTo(DecisionPolicy.ML_UNAVAILABLE);
        assertThat(DecisionPolicy.ML_UNAVAILABLE.decision()).isEqualTo(RiskDecision.REVUE);
        assertThat(DecisionPolicy.CUSTOMER_UNAVAILABLE)
                .isEqualTo(new PolicyOutcome(RiskDecision.REVUE, DecisionReason.CLIENT_INDISPONIBLE));
    }

    @Test
    void approvedOnlyWhenTheModelIsConfident() {
        assertThat(DecisionPolicy.decide(List.of(0)).needsReview()).isFalse();
        assertThat(DecisionPolicy.decide(List.of(1)).needsReview()).isFalse();
    }
}
