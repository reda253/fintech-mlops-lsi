package ma.fintech.risk.service;

import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import ma.fintech.common.events.EventTypes;
import ma.fintech.common.outbox.OutboxPublisher;
import ma.fintech.risk.domain.Assessment;
import ma.fintech.risk.domain.FinalDecision;
import ma.fintech.risk.domain.Review;
import ma.fintech.risk.domain.ReviewStatus;
import ma.fintech.risk.messaging.ReviewCompleted;
import ma.fintech.risk.repository.AssessmentRepository;
import ma.fintech.risk.repository.ReviewRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Human review queue (§3.7). An analyst reads a review with its {@code version}, then decides it. Two
 * guards give the second analyst a 409 instead of overwriting the first (D62): the version sent must
 * still be the stored one (stale read), and {@code @Version} rejects the update if another decision
 * committed in between (race). {@code review.completed} goes through the outbox in the same transaction.
 */
@Service
public class ReviewService {

    private static final Logger log = LoggerFactory.getLogger(ReviewService.class);

    private final ReviewRepository reviews;
    private final AssessmentRepository assessments;
    private final OutboxPublisher outbox;
    private final Clock clock;
    private final MeterRegistry meters;

    public ReviewService(ReviewRepository reviews, AssessmentRepository assessments, OutboxPublisher outbox,
                         Clock clock, MeterRegistry meters) {
        this.reviews = reviews;
        this.assessments = assessments;
        this.outbox = outbox;
        this.clock = clock;
        this.meters = meters;
    }

    /** One query for the page, one for its assessments. */
    @Transactional(readOnly = true)
    public Page<ReviewView> list(ReviewStatus status, Pageable pageable) {
        Page<Review> page = status == null ? reviews.findAll(pageable) : reviews.findByStatus(status, pageable);
        Map<UUID, Assessment> byId = assessments.findAllById(page.map(Review::getAssessmentId).toList()).stream()
                .collect(Collectors.toMap(Assessment::getId, Function.identity()));
        return page.map(review -> new ReviewView(review, byId.get(review.getAssessmentId())));
    }

    @Transactional(readOnly = true)
    public ReviewView get(UUID id) {
        return view(find(id));
    }

    /**
     * @param version the version the analyst read
     * @throws ResponseStatusException 404 if unknown, 409 if already decided
     * @throws ObjectOptimisticLockingFailureException (409) if the review changed since it was read
     */
    @Transactional
    public ReviewView decide(UUID id, FinalDecision decision, String comment, long version, String analyst) {
        Review review = find(id);
        if (!review.isOpen()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Review " + id + " is already decided");
        }
        if (!Objects.equals(review.getVersion(), version)) {
            throw new ObjectOptimisticLockingFailureException(Review.class, id);
        }
        review.decide(decision, analyst, comment, clock.instant());
        reviews.saveAndFlush(review);   // UPDATE ... WHERE version = ?: 0 rows if another decision won

        ReviewView view = view(review);
        outbox.publish(EventTypes.REVIEW_COMPLETED, id.toString(), ReviewCompleted.of(review, view.assessment()),
                analyst);
        Counter.builder("risk.reviews.completed")
                .description("Reviews closed by an analyst, by final decision")
                .tag("final_decision", decision.name())
                .register(meters)
                .increment();
        log.info("Review {} of transaction {} decided {} by {}", id, review.getTransactionId(), decision, analyst);
        return view;
    }

    private Review find(UUID id) {
        return reviews.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No review " + id));
    }

    private ReviewView view(Review review) {
        Assessment assessment = assessments.findById(review.getAssessmentId())
                .orElseThrow(() -> new IllegalStateException("Review " + review.getId() + " without assessment"));
        return new ReviewView(review, assessment);
    }

    /** A review and the assessment that opened it. */
    public record ReviewView(Review review, Assessment assessment) {
    }
}
