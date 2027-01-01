package ma.fintech.risk.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import ma.fintech.risk.domain.Assessment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AssessmentRepository extends JpaRepository<Assessment, UUID> {

    Optional<Assessment> findByTransactionId(UUID transactionId);

    /**
     * Automatic decisions with {@code from <= assessedAt < to}; a null bound is open. Uses
     * {@code ix_assessments_assessed_at} (V1). {@code coalesce}: {@code sum} is null on no rows. The casts
     * type a null bound, which PostgreSQL otherwise rejects ("could not determine data type of parameter").
     */
    @Query("""
            SELECT new ma.fintech.risk.repository.DecisionCounts(
                   count(a),
                   coalesce(sum(CASE WHEN a.decision = ma.fintech.risk.domain.RiskDecision.APPROUVER THEN 1L ELSE 0L END), 0L),
                   coalesce(sum(CASE WHEN a.decision = ma.fintech.risk.domain.RiskDecision.REVUE THEN 1L ELSE 0L END), 0L),
                   coalesce(sum(CASE WHEN a.decision = ma.fintech.risk.domain.RiskDecision.BLOQUER THEN 1L ELSE 0L END), 0L))
            FROM Assessment a
            WHERE (cast(:from AS Instant) IS NULL OR a.assessedAt >= :from)
              AND (cast(:to AS Instant) IS NULL OR a.assessedAt < :to)""")
    DecisionCounts countDecisions(@Param("from") Instant from, @Param("to") Instant to);
}
