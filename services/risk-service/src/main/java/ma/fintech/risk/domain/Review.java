package ma.fintech.risk.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Human review of a REVUE assessment (§3.7). Opened here, in the same transaction as the assessment;
 * closing it (analyst decision, optimistic lock, {@code review.completed}) is the review-queue issue.
 */
@Entity
@Table(name = "reviews")
public class Review {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID assessmentId;

    @Column(nullable = false, updatable = false)
    private UUID transactionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private ReviewStatus status;

    @Column(nullable = false, updatable = false)
    private Instant openedAt;

    @Version
    private Long version;

    protected Review() {
    }

    public static Review openFor(Assessment assessment) {
        Review review = new Review();
        review.id = UUID.randomUUID();
        review.assessmentId = assessment.getId();
        review.transactionId = assessment.getTransactionId();
        review.status = ReviewStatus.OUVERTE;
        review.openedAt = assessment.getAssessedAt();
        return review;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAssessmentId() {
        return assessmentId;
    }

    public ReviewStatus getStatus() {
        return status;
    }
}
