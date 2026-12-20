package ma.fintech.audit.repository;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import ma.fintech.audit.domain.AuditEvent;
import org.springframework.data.jpa.domain.Specification;

/** Filters of {@code GET /api/v1/audit}. A {@code null} value means "no filter". */
public final class AuditSpecs {

    private static final char ESCAPE = '\\';

    private AuditSpecs() {
    }

    /**
     * @param type an exact event type, or a prefix ending on a dot boundary: {@code transaction.decided}
     *             matches the three {@code transaction.decided.*} types, never {@code transaction.decidedX}
     * @param from inclusive, on {@code occurredAt}
     * @param to   exclusive, on {@code occurredAt}
     */
    public static Specification<AuditEvent> matching(String type, String actor, String entityId, UUID correlationId,
                                                     Instant from, Instant to) {
        // Spring Data 4 rejects null parts, so absent filters are dropped; none left = every event.
        return Specification.allOf(Stream.<Specification<AuditEvent>>of(
                        type == null ? null : typeOrPrefix(type),
                        actor == null ? null : attributeIs("actor", actor),
                        entityId == null ? null : attributeIs("entityId", entityId),
                        correlationId == null ? null : attributeIs("correlationId", correlationId),
                        from == null ? null : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("occurredAt"), from),
                        to == null ? null : (root, query, cb) -> cb.lessThan(root.get("occurredAt"), to))
                .filter(Objects::nonNull)
                .toList());
    }

    private static Specification<AuditEvent> typeOrPrefix(String type) {
        String prefix = escapeLike(type) + ".%";
        return (root, query, cb) -> cb.or(
                cb.equal(root.get("type"), type),
                cb.like(root.get("type"), prefix, ESCAPE));
    }

    private static Specification<AuditEvent> attributeIs(String attribute, Object value) {
        return (root, query, cb) -> cb.equal(root.get(attribute), value);
    }

    /** User input is matched literally: {@code %} and {@code _} are not wildcards. */
    static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
