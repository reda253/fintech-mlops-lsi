package ma.fintech.risk.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import ma.fintech.risk.client.CustomerProfileClient;
import ma.fintech.risk.client.MlClient;
import ma.fintech.risk.client.PredictRequest;
import ma.fintech.risk.client.RiskProfile;
import ma.fintech.risk.domain.Assessment;
import ma.fintech.risk.domain.Assessment.Subject;
import ma.fintech.risk.domain.DecisionPolicy;
import ma.fintech.risk.domain.PolicyOutcome;
import ma.fintech.risk.domain.Prediction;
import ma.fintech.risk.domain.Review;
import ma.fintech.risk.domain.ReviewStatus;
import ma.fintech.risk.repository.AssessmentRepository;
import ma.fintech.risk.repository.DecisionCounts;
import ma.fintech.risk.repository.ReviewRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * The synchronous decision path (§2.5, §3.6): customer profile, then {@code /predict}, then the policy.
 * Remote calls run outside any DB transaction; only the final insert is transactional. Every failure
 * ends in REVUE: nothing is approved without the model.
 */
@Service
public class AssessmentService {

    private static final Logger log = LoggerFactory.getLogger(AssessmentService.class);

    private final AssessmentRepository assessments;
    private final ReviewRepository reviews;
    private final CustomerProfileClient customers;
    private final MlClient ml;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final MeterRegistry meters;

    public AssessmentService(AssessmentRepository assessments, ReviewRepository reviews,
                             CustomerProfileClient customers, MlClient ml, TransactionTemplate tx, Clock clock,
                             MeterRegistry meters) {
        this.assessments = assessments;
        this.reviews = reviews;
        this.customers = customers;
        this.ml = ml;
        this.tx = tx;
        this.clock = clock;
        this.meters = meters;
    }

    /** Idempotent on {@code transactionId}: a second call returns the stored assessment (D56). */
    public Assessed assess(Subject subject) {
        Optional<Assessed> existing = find(subject.transactionId());
        if (existing.isPresent()) {
            return existing.get();
        }

        Prediction prediction = null;
        PolicyOutcome outcome;
        Optional<RiskProfile> profile = customers.profile(subject.customerId());
        if (profile.isEmpty()) {
            outcome = DecisionPolicy.CUSTOMER_UNAVAILABLE;
        } else {
            prediction = ml.predict(PredictRequest.of(subject, profile.get())).orElse(null);
            outcome = prediction == null ? DecisionPolicy.ML_UNAVAILABLE
                    : DecisionPolicy.decide(prediction.predictionSet());
        }

        Assessment assessment = new Assessment(subject, outcome, prediction, clock.instant());
        try {
            Assessed saved = tx.execute(status -> save(assessment, outcome));
            count(outcome);
            log.info("Transaction {} assessed: {} ({})", subject.transactionId(), outcome.decision(), outcome.reason());
            return saved;
        } catch (DataIntegrityViolationException e) {
            // Two concurrent calls for the same transaction: the other one won, return its result.
            return find(subject.transactionId()).orElseThrow(() -> e);
        }
    }

    public Assessed get(UUID transactionId) {
        return find(transactionId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "No assessment for transaction " + transactionId));
    }

    /**
     * Automatic decisions with {@code from <= assessedAt < to} (a null bound is open), and the reviews open
     * now. A REVUE stays counted in {@code review} after the analyst decides.
     */
    public Stats stats(Instant from, Instant to) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'from' must be before 'to'");
        }
        DecisionCounts counts = assessments.countDecisions(from, to);
        return new Stats(from, to, counts, reviews.countByStatus(ReviewStatus.OUVERTE));
    }

    private Assessed save(Assessment assessment, PolicyOutcome outcome) {
        assessments.saveAndFlush(assessment);
        UUID reviewId = null;
        if (outcome.needsReview()) {
            reviewId = reviews.saveAndFlush(Review.openFor(assessment)).getId();
        }
        return new Assessed(assessment, reviewId);
    }

    private Optional<Assessed> find(UUID transactionId) {
        return assessments.findByTransactionId(transactionId).map(a -> new Assessed(a,
                reviews.findByAssessmentId(a.getId()).map(Review::getId).orElse(null)));
    }

    private void count(PolicyOutcome outcome) {
        Counter.builder("risk.decisions")
                .description("Risk decisions by decision and reason")
                .tag("decision", outcome.decision().name())
                .tag("reason", outcome.reason().name())
                .register(meters)
                .increment();
    }

    /** An assessment and the review it opened, if any. */
    public record Assessed(Assessment assessment, UUID reviewId) {
    }

    /** Decision counts over a period; null bounds are open. */
    public record Stats(Instant from, Instant to, DecisionCounts counts, long openReviews) {

        /** Share of {@code count} in the total, 0 when there is no decision. */
        public double rate(long count) {
            return counts.total() == 0 ? 0 : (double) count / counts.total();
        }
    }
}
