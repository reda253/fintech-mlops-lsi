package ma.fintech.risk.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One risk assessment per transaction (§3.4), written once and never updated. Keeps what the model
 * said (probability, conformal set, uncertainty, alpha, model name and version, latency) next to the
 * decision, so a later label can be matched with it (§5.9). The ML columns are null when the model was
 * not reached.
 */
@Entity
@Table(name = "assessments")
public class Assessment {

    @Id
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID transactionId;

    @Column(nullable = false, length = 64, updatable = false)
    private String transNum;

    @Column(nullable = false, updatable = false)
    private UUID customerId;

    @Column(nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 32, updatable = false)
    private String category;

    @Column(nullable = false, updatable = false)
    private LocalDateTime transDateTime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10, updatable = false)
    private RiskDecision decision;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24, updatable = false)
    private DecisionReason reason;

    private Double fraudProbability;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "smallint[]")
    private Short[] predictionSet;

    private Double uncertainty;

    @Enumerated(EnumType.STRING)
    @Column(length = 8)
    private UncertaintyLevel uncertaintyLevel;

    private Double alpha;

    @Column(length = 64)
    private String modelName;

    @Column(length = 32)
    private String modelVersion;

    private Double mlLatencyMs;

    @Column(nullable = false, updatable = false)
    private Instant assessedAt;

    protected Assessment() {
    }

    /**
     * @param prediction the model's answer, {@code null} when it was not reached (fail-safe)
     */
    public Assessment(Subject subject, PolicyOutcome outcome, Prediction prediction, Instant assessedAt) {
        this.id = UUID.randomUUID();
        this.transactionId = subject.transactionId();
        this.transNum = subject.transNum();
        this.customerId = subject.customerId();
        this.amount = subject.amount();
        this.category = subject.category();
        this.transDateTime = subject.transDateTime();
        this.decision = outcome.decision();
        this.reason = outcome.reason();
        this.assessedAt = assessedAt;
        if (prediction != null) {
            this.fraudProbability = prediction.fraudProbability();
            this.predictionSet = prediction.predictionSet().stream().map(Integer::shortValue).toArray(Short[]::new);
            this.uncertainty = prediction.uncertainty();
            this.uncertaintyLevel = prediction.uncertaintyLevel();
            this.alpha = prediction.alpha();
            this.modelName = prediction.modelName();
            this.modelVersion = prediction.modelVersion();
            this.mlLatencyMs = prediction.latencyMs();
        }
    }

    /** The transaction being assessed: raw Sparkov fields, as transaction-service sends them. */
    public record Subject(UUID transactionId, String transNum, UUID customerId, LocalDateTime transDateTime,
                          BigDecimal amount, String category, double merchLat, double merchLong) {
    }

    public UUID getId() {
        return id;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public String getTransNum() {
        return transNum;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCategory() {
        return category;
    }

    public LocalDateTime getTransDateTime() {
        return transDateTime;
    }

    public RiskDecision getDecision() {
        return decision;
    }

    public DecisionReason getReason() {
        return reason;
    }

    public Double getFraudProbability() {
        return fraudProbability;
    }

    public List<Integer> getPredictionSet() {
        return predictionSet == null ? null : Arrays.stream(predictionSet).map(Short::intValue).toList();
    }

    public Double getUncertainty() {
        return uncertainty;
    }

    public UncertaintyLevel getUncertaintyLevel() {
        return uncertaintyLevel;
    }

    public Double getAlpha() {
        return alpha;
    }

    public String getModelName() {
        return modelName;
    }

    public String getModelVersion() {
        return modelVersion;
    }

    /** {@code name:version} as transaction-service and the events show it (D57), null without a model answer. */
    public String modelLabel() {
        return modelName == null ? null : modelName + ":" + modelVersion;
    }

    public Double getMlLatencyMs() {
        return mlLatencyMs;
    }

    public Instant getAssessedAt() {
        return assessedAt;
    }
}
