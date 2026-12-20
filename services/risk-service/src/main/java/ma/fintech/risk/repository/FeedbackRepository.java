package ma.fintech.risk.repository;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import ma.fintech.risk.domain.FinalDecision;
import ma.fintech.risk.domain.Label;
import ma.fintech.risk.domain.RiskDecision;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * True labels (§5.9). Plain SQL: the claims need {@code UPDATE ... RETURNING} with {@code SKIP LOCKED},
 * so that several replicas never claim, and count, the same row twice.
 */
@Repository
public class FeedbackRepository {

    private static final String LABELS = """
            FROM (
                SELECT a.*, CASE WHEN f.is_fraud THEN 1 ELSE 0 END AS truth, 'CHARGEBACK' AS source,
                       f.matched_at AS labelled_at
                FROM feedback f JOIN assessments a ON a.trans_num = f.trans_num
                WHERE f.matched_at IS NOT NULL
                UNION ALL
                SELECT a.*, CASE WHEN r.final_decision = 'BLOQUEE' THEN 1 ELSE 0 END, 'ANALYSTE', r.closed_at
                FROM reviews r JOIN assessments a ON a.id = r.assessment_id
                WHERE r.status = 'TRAITEE'
            ) labels
            WHERE labelled_at >= :since
            """;

    private final JdbcClient jdbc;

    public FeedbackRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Stores a label. The first one wins: {@code false} if this {@code transNum} already has one. */
    public boolean insert(String transNum, boolean fraud, Instant reportedAt, Instant receivedAt) {
        return jdbc.sql("""
                        INSERT INTO feedback (trans_num, is_fraud, reported_at, received_at)
                        VALUES (:transNum, :fraud, :reportedAt, :receivedAt)
                        ON CONFLICT (trans_num) DO NOTHING""")
                .param("transNum", transNum)
                .param("fraud", fraud)
                .param("reportedAt", reportedAt == null ? null : Timestamp.from(reportedAt), Types.TIMESTAMP)
                .param("receivedAt", Timestamp.from(receivedAt))
                .update() == 1;
    }

    /** Marks up to {@code limit} labels whose assessment now exists as matched, and returns them. */
    public List<MatchedLabel> claimMatched(Instant now, int limit) {
        return jdbc.sql("""
                        UPDATE feedback f SET matched_at = :now
                        FROM assessments a
                        WHERE a.trans_num = f.trans_num AND f.id IN (
                            SELECT f2.id
                            FROM feedback f2 JOIN assessments a2 ON a2.trans_num = f2.trans_num
                            WHERE f2.matched_at IS NULL
                            ORDER BY f2.received_at
                            LIMIT :limit
                            FOR UPDATE OF f2 SKIP LOCKED)
                        RETURNING a.decision, f.is_fraud, a.prediction_set""")
                .param("now", Timestamp.from(now))
                .param("limit", limit)
                .query((rs, row) -> new MatchedLabel(RiskDecision.valueOf(rs.getString("decision")),
                        rs.getBoolean("is_fraud"), predictionSet(rs)))
                .list();
    }

    /** Marks up to {@code limit} closed reviews whose true label is known as compared, and returns them. */
    public List<ComparedReview> claimReviewed(Instant now, int limit) {
        return jdbc.sql("""
                        UPDATE reviews r SET truth_compared_at = :now
                        FROM assessments a JOIN feedback f ON f.trans_num = a.trans_num
                        WHERE a.id = r.assessment_id AND r.id IN (
                            SELECT r2.id
                            FROM reviews r2
                            JOIN assessments a2 ON a2.id = r2.assessment_id
                            JOIN feedback f2 ON f2.trans_num = a2.trans_num
                            WHERE r2.status = 'TRAITEE' AND r2.truth_compared_at IS NULL
                            ORDER BY r2.closed_at
                            LIMIT :limit
                            FOR UPDATE OF r2 SKIP LOCKED)
                        RETURNING r.final_decision, f.is_fraud""")
                .param("now", Timestamp.from(now))
                .param("limit", limit)
                .query((rs, row) -> new ComparedReview(FinalDecision.valueOf(rs.getString("final_decision")),
                        rs.getBoolean("is_fraud")))
                .list();
    }

    /** Labels usable at or after {@code since}, oldest first. The sort of {@code pageable} is ignored. */
    public Page<Label> labels(Instant since, Pageable pageable) {
        Timestamp from = Timestamp.from(since);
        List<Label> content = jdbc.sql("SELECT * " + LABELS
                        + " ORDER BY labelled_at, trans_num, source LIMIT :limit OFFSET :offset")
                .param("since", from)
                .param("limit", pageable.getPageSize())
                .param("offset", pageable.getOffset())
                .query((rs, row) -> new Label(rs.getString("trans_num"), rs.getObject("transaction_id", UUID.class),
                        RiskDecision.valueOf(rs.getString("decision")), predictionSet(rs),
                        rs.getObject("fraud_probability", Double.class), rs.getString("model_version"),
                        rs.getInt("truth"), Label.Source.valueOf(rs.getString("source")),
                        rs.getTimestamp("labelled_at").toInstant()))
                .list();
        Long total = jdbc.sql("SELECT count(*) " + LABELS).param("since", from).query(Long.class).single();
        return new PageImpl<>(content, pageable, total);
    }

    private static List<Integer> predictionSet(ResultSet rs) throws SQLException {
        Array array = rs.getArray("prediction_set");
        return array == null ? null
                : Arrays.stream((Object[]) array.getArray()).map(n -> ((Number) n).intValue()).toList();
    }

    /** @param predictionSet null when the model was not reached */
    public record MatchedLabel(RiskDecision decision, boolean fraud, List<Integer> predictionSet) {
    }

    public record ComparedReview(FinalDecision finalDecision, boolean fraud) {
    }
}
