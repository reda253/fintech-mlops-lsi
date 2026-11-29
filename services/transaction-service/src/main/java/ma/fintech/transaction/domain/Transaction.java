package ma.fintech.transaction.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/**
 * A card transaction and its decision (§3.4). The card number is never stored (D33): only the
 * customer it resolves to and its last 4 digits.
 *
 * <p>Lifecycle (docs/architecture.md): {@code EN_ATTENTE} → {@code APPROUVEE | EN_REVUE | BLOQUEE}
 * (AUTO), then {@code EN_REVUE} → {@code APPROUVEE | BLOQUEE} (MANUELLE). Each transition checks the
 * current status, so a late assessment, a replayed event or two job replicas can never overwrite a
 * decision.
 */
@Entity
@Table(name = "transactions")
public class Transaction {

    @Id
    private UUID id;

    @Column(nullable = false, length = 64, updatable = false)
    private String transNum;

    @Column(nullable = false, updatable = false)
    private UUID customerId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 4, updatable = false)
    private String cardLast4;

    /** Sparkov {@code trans_date_trans_time}: local time, no zone. */
    @Column(nullable = false, updatable = false)
    private LocalDateTime transDateTime;

    @Column(nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 32, updatable = false)
    private String category;

    @Column(nullable = false, length = 128, updatable = false)
    private String merchant;

    @Column(nullable = false, updatable = false)
    private double merchLat;

    @Column(nullable = false, updatable = false)
    private double merchLong;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TransactionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private DecisionSource decisionSource;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private RiskDecision riskDecision;

    @Enumerated(EnumType.STRING)
    @Column(length = 24)
    private DecisionReason riskReason;

    private Double fraudProbability;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "smallint[]")
    private Short[] predictionSet;

    private Double uncertainty;

    @Column(length = 64)
    private String modelVersion;

    private UUID reviewId;

    /** Request that created the transaction; reused when the job decides it later (D56). */
    @Column(updatable = false)
    private UUID correlationId;

    private Instant lastAttemptAt;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected Transaction() {
    }

    /**
     * A new transaction, {@code EN_ATTENTE} until risk-service has assessed it. One parameter per
     * immutable column of the row, on purpose: no half-built transaction can exist.
     */
    @SuppressWarnings("java:S107")
    public static Transaction pending(String transNum, UUID customerId, String cardLast4, LocalDateTime transDateTime,
                                      BigDecimal amount, String category, String merchant, double merchLat,
                                      double merchLong, UUID correlationId) {
        Transaction tx = new Transaction();
        tx.id = UUID.randomUUID();
        tx.transNum = Objects.requireNonNull(transNum);
        tx.customerId = Objects.requireNonNull(customerId);
        tx.cardLast4 = Objects.requireNonNull(cardLast4);
        tx.transDateTime = Objects.requireNonNull(transDateTime);
        tx.amount = Objects.requireNonNull(amount);
        tx.category = Objects.requireNonNull(category);
        tx.merchant = Objects.requireNonNull(merchant);
        tx.merchLat = merchLat;
        tx.merchLong = merchLong;
        tx.correlationId = correlationId;
        tx.status = TransactionStatus.EN_ATTENTE;
        return tx;
    }

    /**
     * Applies the automatic decision.
     *
     * @return {@code false} (and changes nothing) if the transaction is no longer {@code EN_ATTENTE}
     */
    public boolean applyAssessment(RiskAssessment assessment) {
        if (status != TransactionStatus.EN_ATTENTE) {
            return false;
        }
        status = assessment.decision().status();
        decisionSource = DecisionSource.AUTO;
        riskDecision = assessment.decision();
        riskReason = assessment.reason();
        fraudProbability = assessment.fraudProbability();
        predictionSet = assessment.predictionSet() == null ? null
                : assessment.predictionSet().stream().map(Integer::shortValue).toArray(Short[]::new);
        uncertainty = assessment.uncertainty();
        modelVersion = assessment.modelVersion();
        reviewId = assessment.reviewId();
        return true;
    }

    /**
     * Applies an analyst's final decision ({@code review.completed}).
     *
     * @return {@code false} (and changes nothing) if the transaction is not {@code EN_REVUE}
     * @throws IllegalArgumentException if {@code finalStatus} is not {@code APPROUVEE} or {@code BLOQUEE}
     */
    public boolean applyReview(TransactionStatus finalStatus) {
        if (finalStatus != TransactionStatus.APPROUVEE && finalStatus != TransactionStatus.BLOQUEE) {
            throw new IllegalArgumentException("A review ends in APPROUVEE or BLOQUEE, not " + finalStatus);
        }
        if (status != TransactionStatus.EN_REVUE) {
            return false;
        }
        status = finalStatus;
        decisionSource = DecisionSource.MANUELLE;
        return true;
    }

    /** Records a failed risk call, so the job waits before trying this row again. */
    public void attemptFailed(Instant at) {
        lastAttemptAt = at;
    }

    /** The stored assessment, or {@code null} while {@code EN_ATTENTE}. */
    public RiskAssessment risk() {
        if (riskDecision == null) {
            return null;
        }
        List<Integer> set = predictionSet == null ? null
                : Arrays.stream(predictionSet).map(Short::intValue).toList();
        return new RiskAssessment(riskDecision, riskReason, fraudProbability, set, uncertainty, modelVersion, reviewId);
    }

    public UUID getId() {
        return id;
    }

    public String getTransNum() {
        return transNum;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public String getCardLast4() {
        return cardLast4;
    }

    public LocalDateTime getTransDateTime() {
        return transDateTime;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCategory() {
        return category;
    }

    public String getMerchant() {
        return merchant;
    }

    public double getMerchLat() {
        return merchLat;
    }

    public double getMerchLong() {
        return merchLong;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public DecisionSource getDecisionSource() {
        return decisionSource;
    }

    public UUID getCorrelationId() {
        return correlationId;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
