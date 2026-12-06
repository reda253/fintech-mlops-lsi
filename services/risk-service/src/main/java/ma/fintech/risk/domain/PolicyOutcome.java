package ma.fintech.risk.domain;

import java.util.Objects;

/** What the policy decided and why. */
public record PolicyOutcome(RiskDecision decision, DecisionReason reason) {

    public PolicyOutcome {
        Objects.requireNonNull(decision, "decision");
        Objects.requireNonNull(reason, "reason");
    }

    public boolean needsReview() {
        return decision == RiskDecision.REVUE;
    }
}
