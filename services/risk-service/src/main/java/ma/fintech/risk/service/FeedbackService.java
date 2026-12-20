package ma.fintech.risk.service;

import java.time.Clock;
import java.time.Instant;

import ma.fintech.risk.domain.Label;
import ma.fintech.risk.repository.FeedbackRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/** Receives delayed true labels and serves them to the ML pipeline (§5.9, D19). */
@Service
public class FeedbackService {

    private static final Logger log = LoggerFactory.getLogger(FeedbackService.class);

    private final FeedbackRepository feedback;
    private final Clock clock;

    public FeedbackService(FeedbackRepository feedback, Clock clock) {
        this.feedback = feedback;
        this.clock = clock;
    }

    /** Only stores the label; {@link FeedbackMatchingJob} matches and counts it. A replay changes nothing. */
    public void receive(String transNum, boolean fraud, Instant reportedAt) {
        if (!feedback.insert(transNum, fraud, reportedAt, clock.instant())) {
            log.debug("A label is already stored for this transaction, replay ignored");
        }
    }

    /** @param since null for all labels */
    public Page<Label> labels(Instant since, Pageable pageable) {
        return feedback.labels(since == null ? Instant.EPOCH : since, pageable);
    }
}
