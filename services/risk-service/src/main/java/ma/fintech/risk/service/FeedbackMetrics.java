package ma.fintech.risk.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import ma.fintech.risk.domain.FinalDecision;
import ma.fintech.risk.domain.RiskDecision;
import ma.fintech.risk.repository.FeedbackRepository.ComparedReview;
import ma.fintech.risk.repository.FeedbackRepository.MatchedLabel;
import org.springframework.stereotype.Component;

/**
 * Production performance counters (§5.9). Every series exists at 0 from startup: Prometheus cannot see
 * the first increment of a series that appears at 1, and frauds are rare.
 */
@Component
public class FeedbackMetrics {

    private static final String TRUTH = "truth";

    private final MeterRegistry meters;

    public FeedbackMetrics(MeterRegistry meters) {
        this.meters = meters;
        for (boolean fraud : new boolean[] {false, true}) {
            for (RiskDecision decision : RiskDecision.values()) {
                feedback(decision, fraud);
            }
            for (FinalDecision decision : FinalDecision.values()) {
                agreement(decision, fraud);
            }
            evaluated(fraud);
            covered(fraud);
        }
    }

    public void matched(MatchedLabel label) {
        feedback(label.decision(), label.fraud()).increment();
        // Without a model answer there is no set: not a conformal error, so not evaluated.
        if (label.predictionSet() != null) {
            evaluated(label.fraud()).increment();
            if (label.predictionSet().contains(label.fraud() ? 1 : 0)) {
                covered(label.fraud()).increment();
            }
        }
    }

    public void reviewed(ComparedReview review) {
        agreement(review.finalDecision(), review.fraud()).increment();
    }

    private Counter feedback(RiskDecision decision, boolean fraud) {
        return Counter.builder("risk.feedback")
                .description("True labels matched with a decision (production confusion matrix)")
                .tag("decision", decision.name()).tag(TRUTH, truth(fraud)).register(meters);
    }

    private Counter evaluated(boolean fraud) {
        return Counter.builder("risk.conformal.evaluated")
                .description("Labels matched with a decision that has a prediction set")
                .tag(TRUTH, truth(fraud)).register(meters);
    }

    private Counter covered(boolean fraud) {
        return Counter.builder("risk.conformal.covered")
                .description("Evaluated labels that are in the prediction set")
                .tag(TRUTH, truth(fraud)).register(meters);
    }

    private Counter agreement(FinalDecision decision, boolean fraud) {
        return Counter.builder("risk.review.agreement")
                .description("Analyst decisions compared with the true label")
                .tag("analyst_decision", decision.name()).tag(TRUTH, truth(fraud)).register(meters);
    }

    private static String truth(boolean fraud) {
        return fraud ? "1" : "0";
    }
}
