package ma.fintech.transaction.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.UUID;

import ma.fintech.common.correlation.CorrelationId;
import ma.fintech.common.outbox.OutboxPublisher;
import ma.fintech.transaction.client.CustomerClient;
import ma.fintech.transaction.client.CustomerClient.CardOwner;
import ma.fintech.transaction.client.RiskClient;
import ma.fintech.transaction.client.RiskClient.AssessRequest;
import ma.fintech.transaction.domain.RiskAssessment;
import ma.fintech.transaction.domain.Transaction;
import ma.fintech.transaction.domain.TransactionStatus;
import ma.fintech.transaction.repository.TransactionRepository;
import ma.fintech.transaction.repository.TransactionSpecs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Intake and lifecycle of transactions (§3.4). The decision path is synchronous; no database
 * transaction is ever held open while waiting for another service:
 *
 * <ol>
 *   <li>replay: a known {@code transNum} returns the stored transaction (idempotency, §9.6);</li>
 *   <li>card → customer through customer-service (D33);</li>
 *   <li>short transaction 1: insert {@code EN_ATTENTE};</li>
 *   <li>risk-service call (2 s, circuit breaker);</li>
 *   <li>short transaction 2: apply the decision and write {@code transaction.decided.*} to the outbox.</li>
 * </ol>
 *
 * If risk-service fails the transaction stays {@code EN_ATTENTE} and {@link ReevaluationJob} retries
 * it. Nothing is ever approved without an assessment.
 */
@Service
public class TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);

    /** Sparkov format of {@code trans_date_trans_time}, sent as is to risk-service. */
    public static final DateTimeFormatter TRANS_DATE_TIME = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    /** What {@link #create} did, so the API can pick 201, 200 or 202. */
    public enum Outcome { DECIDED, REPLAYED, PENDING }

    public record Created(Transaction transaction, Outcome outcome) {
    }

    private final TransactionRepository transactions;
    private final CustomerClient customers;
    private final RiskClient risk;
    private final OutboxPublisher outbox;
    private final TransactionTemplate tx;

    public TransactionService(TransactionRepository transactions, CustomerClient customers, RiskClient risk,
                              OutboxPublisher outbox, TransactionTemplate tx) {
        this.transactions = transactions;
        this.customers = customers;
        this.risk = risk;
        this.outbox = outbox;
        this.tx = tx;
    }

    public Created create(NewTransaction in) {
        Optional<Transaction> known = transactions.findByTransNum(in.transNum());
        if (known.isPresent()) {
            return new Created(known.get(), Outcome.REPLAYED);
        }
        CardOwner owner = customers.lookup(in.cardNumber());
        Transaction pending = Transaction.pending(in.transNum(), owner.customerId(), owner.cardLast4(),
                in.transDateTime(), in.amount(), in.category(), in.merchant(), in.merchLat(), in.merchLong(),
                CorrelationId.current().map(UUID::fromString).orElse(null));
        try {
            tx.executeWithoutResult(status -> transactions.saveAndFlush(pending));
        } catch (DataIntegrityViolationException e) {
            // Same transNum inserted concurrently (Traefik retry while the first try is in flight).
            return transactions.findByTransNum(in.transNum())
                    .map(existing -> new Created(existing, Outcome.REPLAYED))
                    .orElseThrow(() -> e);
        }
        Transaction result = assessAndDecide(pending);
        return new Created(result, result.getStatus() == TransactionStatus.EN_ATTENTE ? Outcome.PENDING : Outcome.DECIDED);
    }

    /**
     * Sends the transaction to risk-service and applies the answer. Used by {@link #create} and by the
     * re-evaluation job; risk-service is idempotent on {@code transactionId}, so calling twice is safe.
     *
     * @return the transaction as stored afterwards (still {@code EN_ATTENTE} if risk-service failed)
     */
    public Transaction assessAndDecide(Transaction pending) {
        Optional<RiskAssessment> assessment = risk.assess(assessRequest(pending));
        if (assessment.isEmpty()) {
            return pending;
        }
        try {
            return tx.execute(status -> decide(pending.getId(), assessment.get()));
        } catch (OptimisticLockingFailureException e) {
            // Decided at the same moment by another path (job on another replica): keep that decision.
            log.info("Transaction {} decided concurrently, keeping the stored decision", pending.getId());
            return get(pending.getId());
        }
    }

    private Transaction decide(UUID id, RiskAssessment assessment) {
        Transaction current = transactions.findById(id).orElseThrow();
        if (current.applyAssessment(assessment)) {
            transactions.flush();
            outbox.publish(DecidedEvent.typeFor(current.getStatus()), id.toString(), DecidedEvent.of(current));
        }
        return current;
    }

    /**
     * {@code review.completed}: an analyst closed the review of an {@code EN_REVUE} transaction. Runs
     * inside the idempotent consumer's transaction. Anything but {@code EN_REVUE} is left untouched.
     */
    public void applyReview(UUID transactionId, TransactionStatus finalStatus) {
        Optional<Transaction> found = transactions.findById(transactionId);
        if (found.isEmpty()) {
            log.warn("review.completed for unknown transaction {}, ignored", transactionId);
            return;
        }
        Transaction transaction = found.get();
        if (!transaction.applyReview(finalStatus)) {
            log.info("review.completed for transaction {} in status {}, ignored", transactionId, transaction.getStatus());
        }
    }

    public Transaction get(UUID id) {
        return transactions.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No transaction " + id));
    }

    public Page<Transaction> search(TransactionStatus status, UUID customerId, LocalDateTime from, LocalDateTime to,
                                    BigDecimal minAmount, BigDecimal maxAmount, Pageable pageable) {
        return transactions.findAll(TransactionSpecs.matching(status, customerId, from, to, minAmount, maxAmount), pageable);
    }

    static AssessRequest assessRequest(Transaction t) {
        return new AssessRequest(t.getId(), t.getTransNum(), t.getCustomerId(), TRANS_DATE_TIME.format(t.getTransDateTime()),
                t.getAmount(), t.getCategory(), t.getMerchLat(), t.getMerchLong());
    }
}
