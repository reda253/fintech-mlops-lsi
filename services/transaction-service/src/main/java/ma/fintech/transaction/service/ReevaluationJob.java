package ma.fintech.transaction.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import ma.fintech.common.correlation.CorrelationId;
import ma.fintech.transaction.client.RiskClient;
import ma.fintech.transaction.config.TransactionProperties;
import ma.fintech.transaction.config.TransactionProperties.Reevaluation;
import ma.fintech.transaction.domain.Transaction;
import ma.fintech.transaction.domain.TransactionStatus;
import ma.fintech.transaction.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sends {@code EN_ATTENTE} transactions to risk-service again, every 30 s (§3.6, D56).
 *
 * <p>Several replicas run this job. Rows are claimed in one short statement ({@code FOR UPDATE SKIP
 * LOCKED} + {@code last_attempt_at}), so two replicas never take the same row in the same tick and no
 * lock is held during the HTTP call. A row is only picked once it is {@code min-age} old, which leaves
 * the request that created it time to finish. Even a double call is harmless: risk-service is
 * idempotent on {@code transactionId} and the transition only applies from {@code EN_ATTENTE}.
 */
@Component
public class ReevaluationJob {

    private static final Logger log = LoggerFactory.getLogger(ReevaluationJob.class);

    private final TransactionService service;
    private final TransactionRepository transactions;
    private final RiskClient risk;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final Reevaluation settings;

    public ReevaluationJob(TransactionService service, TransactionRepository transactions, RiskClient risk,
                           JdbcClient jdbc, Clock clock, TransactionProperties properties, MeterRegistry meters) {
        this.service = service;
        this.transactions = transactions;
        this.risk = risk;
        this.jdbc = jdbc;
        this.clock = clock;
        this.settings = properties.reevaluation();
        Gauge.builder("transactions.pending", transactions, repo -> repo.countByStatus(TransactionStatus.EN_ATTENTE))
                .description("Transactions waiting for a risk decision (EN_ATTENTE)")
                .register(meters);
    }

    @Scheduled(fixedDelayString = "${transaction.reevaluation.interval-ms:30000}",
            initialDelayString = "${transaction.reevaluation.interval-ms:30000}")
    public void run() {
        reevaluatePending();
    }

    /** @return how many transactions got a decision in this tick */
    public int reevaluatePending() {
        if (!risk.acceptingCalls()) {
            log.debug("Risk circuit open, re-evaluation skipped");
            return 0;
        }
        List<UUID> claimed = claim();
        int decided = 0;
        for (UUID id : claimed) {
            if (!risk.acceptingCalls()) {
                log.info("Risk circuit opened during re-evaluation, {} transactions left for the next tick",
                        claimed.size() - decided);
                break;
            }
            if (reevaluate(id)) {
                decided++;
            }
        }
        if (!claimed.isEmpty()) {
            log.info("Re-evaluation: {} of {} EN_ATTENTE transactions decided", decided, claimed.size());
        }
        return decided;
    }

    private boolean reevaluate(UUID id) {
        Transaction pending = transactions.findById(id).orElse(null);
        if (pending == null || pending.getStatus() != TransactionStatus.EN_ATTENTE) {
            return false;
        }
        // The event and the risk call carry the id of the request that created the transaction.
        if (pending.getCorrelationId() != null) {
            MDC.put(CorrelationId.MDC_KEY, pending.getCorrelationId().toString());
        }
        try {
            return service.assessAndDecide(pending).getStatus() != TransactionStatus.EN_ATTENTE;
        } catch (RuntimeException e) {
            log.warn("Re-evaluation of transaction {} failed: {}", id, e.toString());
            return false;
        } finally {
            MDC.remove(CorrelationId.MDC_KEY);
        }
    }

    /** Marks up to {@code batch-size} old enough {@code EN_ATTENTE} rows as attempted now and returns them. */
    List<UUID> claim() {
        Instant now = clock.instant();
        Timestamp cutoff = Timestamp.from(now.minus(settings.minAge()));
        return jdbc.sql("""
                        UPDATE transactions SET last_attempt_at = :now
                        WHERE id IN (
                            SELECT id FROM transactions
                            WHERE status = 'EN_ATTENTE' AND created_at < :cutoff
                              AND (last_attempt_at IS NULL OR last_attempt_at < :cutoff)
                            ORDER BY created_at
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED)
                        RETURNING id""")
                .param("now", Timestamp.from(now))
                .param("cutoff", cutoff)
                .param("limit", settings.batchSize())
                .query(UUID.class)
                .list();
    }
}
