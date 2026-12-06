package ma.fintech.risk.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import ma.fintech.risk.client.CustomerProfileClient;
import ma.fintech.risk.client.MlClient;
import ma.fintech.risk.domain.Assessment;
import ma.fintech.risk.domain.Assessment.Subject;
import ma.fintech.risk.domain.DecisionPolicy;
import ma.fintech.risk.repository.AssessmentRepository;
import ma.fintech.risk.repository.ReviewRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** The branches the API test cannot reach deterministically: a concurrent insert of the same transaction. */
class AssessmentServiceTest {

    private final AssessmentRepository assessments = mock(AssessmentRepository.class);
    private final ReviewRepository reviews = mock(ReviewRepository.class);
    private final CustomerProfileClient customers = mock(CustomerProfileClient.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private AssessmentService service;
    private Subject subject;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC);
        service = new AssessmentService(assessments, reviews, customers, mock(MlClient.class), tx, clock,
                new SimpleMeterRegistry());
        subject = new Subject(UUID.randomUUID(), "t-1", UUID.randomUUID(), LocalDateTime.parse("2020-07-14T02:13:45"),
                new BigDecimal("50.00"), "travel", 36.0, -81.0);
        given(customers.profile(subject.customerId())).willReturn(Optional.empty());
        given(tx.execute(any())).willThrow(new DataIntegrityViolationException("duplicate"));
    }

    @Test
    void concurrentInsertReturnsTheWinnersAssessment() {
        Assessment winner = new Assessment(subject, DecisionPolicy.CUSTOMER_UNAVAILABLE, null, Instant.now());
        given(assessments.findByTransactionId(subject.transactionId()))
                .willReturn(Optional.empty(), Optional.of(winner));
        given(reviews.findByAssessmentId(winner.getId())).willReturn(Optional.empty());

        assertThat(service.assess(subject).assessment()).isSameAs(winner);
    }

    @Test
    void otherIntegrityErrorsPropagate() {
        given(assessments.findByTransactionId(subject.transactionId())).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.assess(subject)).isInstanceOf(DataIntegrityViolationException.class);
    }
}
