package ma.fintech.transaction.repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import ma.fintech.transaction.domain.Transaction;
import ma.fintech.transaction.domain.TransactionStatus;
import org.springframework.data.jpa.domain.Specification;

/** Filters of {@code GET /api/v1/transactions}. A {@code null} value means "no filter". */
public final class TransactionSpecs {

    private TransactionSpecs() {
    }

    /**
     * @param from inclusive, on {@code transDateTime}
     * @param to   exclusive, on {@code transDateTime}
     */
    public static Specification<Transaction> matching(TransactionStatus status, UUID customerId, LocalDateTime from,
                                                      LocalDateTime to, BigDecimal minAmount, BigDecimal maxAmount) {
        // Spring Data 4 rejects null parts, so absent filters are dropped; none left = every transaction.
        return Specification.allOf(Stream.<Specification<Transaction>>of(
                        status == null ? null : attributeIs("status", status),
                        customerId == null ? null : attributeIs("customerId", customerId),
                        from == null ? null : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("transDateTime"), from),
                        to == null ? null : (root, query, cb) -> cb.lessThan(root.get("transDateTime"), to),
                        minAmount == null ? null : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("amount"), minAmount),
                        maxAmount == null ? null : (root, query, cb) -> cb.lessThanOrEqualTo(root.get("amount"), maxAmount))
                .filter(Objects::nonNull)
                .toList());
    }

    private static Specification<Transaction> attributeIs(String attribute, Object value) {
        return (root, query, cb) -> cb.equal(root.get(attribute), value);
    }
}
