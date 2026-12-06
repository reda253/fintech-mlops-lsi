package ma.fintech.risk.repository;

import java.util.Optional;
import java.util.UUID;

import ma.fintech.risk.domain.Review;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReviewRepository extends JpaRepository<Review, UUID> {

    Optional<Review> findByAssessmentId(UUID assessmentId);
}
