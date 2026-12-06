package ma.fintech.risk.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import ma.fintech.common.events.EventTypes;
import ma.fintech.common.outbox.OutboxPublisher;
import ma.fintech.risk.domain.Assessment;
import ma.fintech.risk.domain.Assessment.Subject;
import ma.fintech.risk.domain.DecisionPolicy;
import ma.fintech.risk.domain.FinalDecision;
import ma.fintech.risk.domain.Review;
import ma.fintech.risk.domain.ReviewStatus;
import ma.fintech.risk.messaging.ReviewCompleted;
import ma.fintech.risk.repository.AssessmentRepository;
import ma.fintech.risk.repository.ReviewRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

class ReviewServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-20T14:09:40Z");

    private final ReviewRepository reviews = mock(ReviewRepository.class);
    private final AssessmentRepository assessments = mock(AssessmentRepository.class);
    private final OutboxPublisher outbox = mock(OutboxPublisher.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final ReviewService service = new ReviewService(reviews, assessments, outbox,
            Clock.fixed(NOW, ZoneOffset.UTC), meters);

    private Assessment assessment;
    private Review review;

    @BeforeEach
    void setUp() {
        UUID transaction = UUID.randomUUID();
        assessment = new Assessment(new Subject(transaction, "tn", UUID.randomUUID(),
                LocalDateTime.parse("2020-07-14T02:13:45"), new BigDecimal("300.00"), "shopping_net", 36.0, -82.0),
                DecisionPolicy.ML_UNAVAILABLE, null, NOW.minusSeconds(300));
        review = Review.openFor(assessment);
        ReflectionTestUtils.setField(review, "version", 0L);
        given(reviews.findById(review.getId())).willReturn(Optional.of(review));
        given(assessments.findById(assessment.getId())).willReturn(Optional.of(assessment));
    }

    @Test
    void decidePublishesReviewCompletedWithTheAnalystAsActor() {
        var view = service.decide(review.getId(), FinalDecision.APPROUVEE, "ok", 0, "analyste1");

        assertThat(view.review().getStatus()).isEqualTo(ReviewStatus.TRAITEE);
        assertThat(view.assessment()).isSameAs(assessment);
        then(reviews).should().saveAndFlush(review);
        then(outbox).should().publish(EventTypes.REVIEW_COMPLETED, review.getId().toString(),
                new ReviewCompleted(review.getId(), assessment.getTransactionId(), FinalDecision.APPROUVEE,
                        "analyste1", "ok", null, assessment.getAssessedAt(), NOW),
                "analyste1");
        assertThat(meters.get("risk.reviews.completed").tag("final_decision", "APPROUVEE").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void staleVersionIsAnOptimisticLockFailure() {
        assertThatThrownBy(() -> service.decide(review.getId(), FinalDecision.BLOQUEE, null, 3, "analyste1"))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(review.isOpen()).isTrue();
        then(outbox).should(never()).publish(anyString(), anyString(), any(), anyString());
    }

    @Test
    void decidedReviewIsAConflict() {
        review.decide(FinalDecision.APPROUVEE, "analyste1", null, NOW);

        assertThatThrownBy(() -> service.decide(review.getId(), FinalDecision.BLOQUEE, null, 0, "analyste2"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
        then(outbox).should(never()).publish(anyString(), anyString(), any(), anyString());
    }

    @Test
    void unknownReviewIsNotFound() {
        UUID id = UUID.randomUUID();
        given(reviews.findById(id)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(id))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void listJoinsEachReviewWithItsAssessment() {
        Pageable pageable = PageRequest.of(0, 20);
        Page<Review> page = new PageImpl<>(List.of(review), pageable, 1);
        given(reviews.findByStatus(ReviewStatus.OUVERTE, pageable)).willReturn(page);
        given(reviews.findAll(pageable)).willReturn(page);
        given(assessments.findAllById(List.of(assessment.getId()))).willReturn(List.of(assessment));

        assertThat(service.list(ReviewStatus.OUVERTE, pageable).getContent())
                .singleElement().satisfies(view -> assertThat(view.assessment()).isSameAs(assessment));
        assertThat(service.list(null, pageable).getTotalElements()).isOne();
    }
}
