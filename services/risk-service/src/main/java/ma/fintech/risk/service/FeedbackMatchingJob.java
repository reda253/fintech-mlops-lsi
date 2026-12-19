package ma.fintech.risk.service;

import java.time.Clock;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import ma.fintech.risk.config.RiskProperties;
import ma.fintech.risk.repository.FeedbackRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Matches true labels with assessments and analyst decisions, then counts them (§5.9, D67).
 *
 * <p>A label, its assessment and the review decision can arrive in any order. Looking for all of them
 * here, instead of on each write, covers every order and keeps the decision path untouched. Every replica
 * runs the job: each row is claimed by one of them. Counters move after the claim commits, so a crash in
 * between loses a count but never doubles one.
 */
@Component
public class FeedbackMatchingJob {

    private static final Logger log = LoggerFactory.getLogger(FeedbackMatchingJob.class);

    private final FeedbackRepository feedback;
    private final FeedbackMetrics metrics;
    private final Clock clock;
    private final int batchSize;

    public FeedbackMatchingJob(FeedbackRepository feedback, FeedbackMetrics metrics, Clock clock,
                               RiskProperties properties) {
        this.feedback = feedback;
        this.metrics = metrics;
        this.clock = clock;
        this.batchSize = properties.feedback().batchSize();
    }

    @Scheduled(fixedDelayString = "${risk.feedback.interval-ms}", initialDelayString = "${risk.feedback.interval-ms}")
    public void run() {
        int matched = drain(() -> feedback.claimMatched(clock.instant(), batchSize), metrics::matched);
        int reviewed = drain(() -> feedback.claimReviewed(clock.instant(), batchSize), metrics::reviewed);
        if (matched + reviewed > 0) {
            log.info("Feedback: {} labels matched, {} analyst decisions compared", matched, reviewed);
        }
    }

    private <T> int drain(Supplier<List<T>> claim, Consumer<T> count) {
        int total = 0;
        List<T> batch;
        do {
            batch = claim.get();
            batch.forEach(count);
            total += batch.size();
        } while (batch.size() == batchSize);
        return total;
    }
}
