package ma.fintech.audit.repository;

import ma.fintech.audit.domain.AuditEvent;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/**
 * Read-only on purpose: a plain {@link Repository} exposes no {@code save} or {@code delete}. The only
 * write is the {@code INSERT … ON CONFLICT} of {@code AuditRecorder}.
 */
public interface AuditEventRepository extends Repository<AuditEvent, Long> {

    Page<AuditEvent> findAll(Specification<AuditEvent> filter, Pageable pageable);
}
