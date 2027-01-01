package ma.fintech.risk.service;

import java.util.List;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import ma.fintech.risk.domain.FinalDecision;
import ma.fintech.risk.domain.RiskDecision;
import ma.fintech.risk.repository.FeedbackRepository.ComparedReview;
import ma.fintech.risk.repository.FeedbackRepository.MatchedLabel;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FeedbackMetricsTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final FeedbackMetrics metrics = new FeedbackMetrics(meters);

    /** Prometheus misses the first increment of a series that does not exist yet. */
    @Test
    void everySeriesExistsAtZeroFromStartup() {
        assertThat(meters.find("risk.feedback").counters()).hasSize(6);
        assertThat(meters.find("risk.conformal.evaluated").counters()).hasSize(2);
        assertThat(meters.find("risk.conformal.covered").counters()).hasSize(2);
        assertThat(meters.find("risk.review.agreement").counters()).hasSize(4);
        assertThat(meters.getMeters()).hasSize(14);
    }

    @Test
    void truthInTheSetIsCovered() {
        metrics.matched(new MatchedLabel(RiskDecision.REVUE, true, List.of(0, 1)));

        assertThat(count("risk.feedback", "decision", "REVUE", "truth", "1")).isOne();
        assertThat(count("risk.conformal.evaluated", "truth", "1")).isOne();
        assertThat(count("risk.conformal.covered", "truth", "1")).isOne();
        assertThat(count("risk.conformal.covered", "truth", "0")).isZero();
    }

    @Test
    void missedFraudIsEvaluatedButNotCovered() {
        metrics.matched(new MatchedLabel(RiskDecision.APPROUVER, true, List.of(0)));

        assertThat(count("risk.feedback", "decision", "APPROUVER", "truth", "1")).isOne();
        assertThat(count("risk.conformal.evaluated", "truth", "1")).isOne();
        assertThat(count("risk.conformal.covered", "truth", "1")).isZero();
    }

    @Test
    void emptySetNeverCovers() {
        metrics.matched(new MatchedLabel(RiskDecision.REVUE, false, List.of()));

        assertThat(count("risk.conformal.evaluated", "truth", "0")).isOne();
        assertThat(count("risk.conformal.covered", "truth", "0")).isZero();
    }

    @Test
    void decisionWithoutTheModelDoesNotLowerTheCoverage() {
        metrics.matched(new MatchedLabel(RiskDecision.REVUE, false, null));

        assertThat(count("risk.feedback", "decision", "REVUE", "truth", "0")).isOne();
        assertThat(count("risk.conformal.evaluated", "truth", "0")).isZero();
    }

    @Test
    void comparesTheAnalystWithTheTruth() {
        metrics.reviewed(new ComparedReview(FinalDecision.APPROUVEE, true));

        assertThat(count("risk.review.agreement", "analyst_decision", "APPROUVEE", "truth", "1")).isOne();
    }

    private double count(String name, String... tags) {
        return meters.get(name).tags(tags).counter().count();
    }
}
