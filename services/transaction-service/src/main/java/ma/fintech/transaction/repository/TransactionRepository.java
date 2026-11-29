package ma.fintech.transaction.repository;

import java.util.Optional;
import java.util.UUID;

import ma.fintech.transaction.domain.Transaction;
import ma.fintech.transaction.domain.TransactionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface TransactionRepository extends JpaRepository<Transaction, UUID>, JpaSpecificationExecutor<Transaction> {

    /** The idempotency key (unique index {@code uq_transactions_trans_num}). */
    Optional<Transaction> findByTransNum(String transNum);

    long countByStatus(TransactionStatus status);
}
