package ma.fintech.risk.repository;

import java.util.Optional;
import java.util.UUID;

import ma.fintech.risk.domain.Assessment;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AssessmentRepository extends JpaRepository<Assessment, UUID> {

    Optional<Assessment> findByTransactionId(UUID transactionId);
}
