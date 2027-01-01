package ma.fintech.risk.repository;

import java.util.Optional;
import java.util.UUID;

import ma.fintech.risk.domain.Review;
import ma.fintech.risk.domain.ReviewStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReviewRepository extends JpaRepository<Review, UUID> {

    Optional<Review> findByAssessmentId(UUID assessmentId);

    Page<Review> findByStatus(ReviewStatus status, Pageable pageable);

    long countByStatus(ReviewStatus status);
}
