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
 * Human review of a REVUE assessment (§3.7). Opened in the same transaction as the assessment, closed
 * once by an analyst. {@code @Version} makes the second of two concurrent decisions fail with an
 * optimistic-lock error (409) instead of overwriting the first.
 */
@Entity
@Table(name = "reviews")
public class Review {

    public static final int MAX_COMMENT = 1000;

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID assessmentId;

    @Column(nullable = false, updatable = false)
    private UUID transactionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 8)
    private ReviewStatus status;

    @Column(length = 64)
    private String analyst;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private FinalDecision finalDecision;

    @Column(length = MAX_COMMENT)
    private String comment;

    @Column(nullable = false, updatable = false)
    private Instant openedAt;

    private Instant closedAt;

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

    /**
     * Closes the review. Only an {@code OUVERTE} review can be decided.
     *
     * @throws IllegalStateException if the review is already {@code TRAITEE}
     */
    public void decide(FinalDecision decision, String analyst, String comment, Instant now) {
        if (!isOpen()) {
            throw new IllegalStateException("Review " + id + " is already " + status);
        }
        this.status = ReviewStatus.TRAITEE;
        this.finalDecision = decision;
        this.analyst = analyst;
        this.comment = comment;
        this.closedAt = now;
    }

    public boolean isOpen() {
        return status == ReviewStatus.OUVERTE;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAssessmentId() {
        return assessmentId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public ReviewStatus getStatus() {
        return status;
    }

    public String getAnalyst() {
        return analyst;
    }

    public FinalDecision getFinalDecision() {
        return finalDecision;
    }

    public String getComment() {
        return comment;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public Long getVersion() {
        return version;
    }
}
