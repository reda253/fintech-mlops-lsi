package ma.fintech.risk.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import ma.fintech.risk.domain.Assessment;
import ma.fintech.risk.domain.Assessment.Subject;
import ma.fintech.risk.domain.DecisionPolicy;
import ma.fintech.risk.domain.FinalDecision;
import ma.fintech.risk.domain.PolicyOutcome;
import ma.fintech.risk.domain.Prediction;
import ma.fintech.risk.domain.Review;
import ma.fintech.risk.domain.UncertaintyLevel;
import ma.fintech.risk.repository.AssessmentRepository;
import ma.fintech.risk.repository.ReviewRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /api/v1/risk/stats} against a real PostgreSQL: counts of automatic decisions by
 * {@code assessedAt}, and the reviews open now. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.flyway.create-schemas=true",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "fintech.outbox.relay-interval-ms=3600000",
        "risk.feedback.interval-ms=3600000"})
@AutoConfigureMockMvc
@Import(StatsApiTest.Containers.class)
@Testcontainers(disabledWithoutDocker = true)
class StatsApiTest {

    private static final String STATS = "/api/v1/risk/stats";
    private static final Instant DAY1 = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant DAY2 = Instant.parse("2026-12-02T00:00:00Z");
    private static final Instant DAY3 = Instant.parse("2026-12-03T00:00:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:16-alpine");
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AssessmentRepository assessments;
    @Autowired ReviewRepository reviews;
    @MockitoBean JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM feedback");
        jdbc.update("DELETE FROM reviews");
        jdbc.update("DELETE FROM assessments");
        given(jwtDecoder.decode(anyString())).willAnswer(call -> switch (call.<String>getArgument(0)) {
            case "ADMIN", "ANALYSTE", "SIMULATEUR" -> jwt(call.getArgument(0));
            default -> throw new BadJwtException("bad signature");
        });
    }

    @Test
    void emptyDatabaseGivesZerosNotErrors() throws Exception {
        stats(null, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.approved").value(0))
                .andExpect(jsonPath("$.review").value(0))
                .andExpect(jsonPath("$.blocked").value(0))
                .andExpect(jsonPath("$.approvalRate").value(0.0))
                .andExpect(jsonPath("$.reviewRate").value(0.0))
                .andExpect(jsonPath("$.blockRate").value(0.0))
                .andExpect(jsonPath("$.openReviews").value(0))
                .andExpect(jsonPath("$.from").value(nullValue()))
                .andExpect(jsonPath("$.to").value(nullValue()));
    }

    @Test
    void countsAutomaticDecisionsAndTheirRates() throws Exception {
        assess(List.of(0), DAY1);
        assess(List.of(0), DAY1);
        assess(List.of(0, 1), DAY1);
        assess(List.of(1), DAY1);

        stats(null, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.approved").value(2))
                .andExpect(jsonPath("$.review").value(1))
                .andExpect(jsonPath("$.blocked").value(1))
                .andExpect(jsonPath("$.approvalRate").value(closeTo(0.5, 1e-9)))
                .andExpect(jsonPath("$.reviewRate").value(closeTo(0.25, 1e-9)))
                .andExpect(jsonPath("$.blockRate").value(closeTo(0.25, 1e-9)))
                .andExpect(jsonPath("$.openReviews").value(1));
    }

    @Test
    void decidedReviewStaysInReviewButIsNoLongerOpen() throws Exception {
        Review decided = assess(List.of(0, 1), DAY1);
        assess(null, DAY1); // model not reached: REVUE ML_INDISPONIBLE, also counted in review
        close(decided, FinalDecision.BLOQUEE);

        stats(null, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.review").value(2))
                .andExpect(jsonPath("$.blocked").value(0))
                .andExpect(jsonPath("$.openReviews").value(1));
    }

    @Test
    void periodIncludesFromExcludesToAndKeepsOpenReviewsCurrent() throws Exception {
        assess(List.of(0), DAY1);
        assess(List.of(1), DAY2);
        assess(List.of(0, 1), DAY3);

        stats(DAY2, DAY3).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.blocked").value(1))
                .andExpect(jsonPath("$.blockRate").value(closeTo(1.0, 1e-9)))
                .andExpect(jsonPath("$.openReviews").value(1))
                .andExpect(jsonPath("$.from").value(DAY2.toString()))
                .andExpect(jsonPath("$.to").value(DAY3.toString()));
        stats(DAY2, null).andExpect(jsonPath("$.total").value(2));
        stats(null, DAY2).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.approved").value(1));
    }

    @Test
    void fromMustBeBeforeTo() throws Exception {
        stats(DAY2, DAY2).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
        stats(DAY3, DAY2).andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"yesterday", "2026-12-01"})
    void unreadableDateIsRejected(String from) throws Exception {
        mvc.perform(get(STATS).param("from", from).header(HttpHeaders.AUTHORIZATION, "Bearer ADMIN"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void onlyAdminAndAnalystReadStats() throws Exception {
        mvc.perform(get(STATS).header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE")).andExpect(status().isOk());
        mvc.perform(get(STATS).header(HttpHeaders.AUTHORIZATION, "Bearer SIMULATEUR"))
                .andExpect(status().isForbidden());
        mvc.perform(get(STATS)).andExpect(status().isUnauthorized());
        mvc.perform(post(STATS).header(HttpHeaders.AUTHORIZATION, "Bearer ADMIN"))
                .andExpect(status().isForbidden());
    }

    // ---- helpers

    /** An assessment made from {@code set} (null: model not reached) at {@code at}, and its review, if any. */
    private Review assess(List<Integer> set, Instant at) {
        PolicyOutcome outcome = set == null ? DecisionPolicy.ML_UNAVAILABLE : DecisionPolicy.decide(set);
        Prediction prediction = set == null ? null
                : new Prediction(0.45, set, 0.85, UncertaintyLevel.ELEVEE, 0.02, "fraud-detector", "1", 2.5);
        Assessment assessment = assessments.saveAndFlush(new Assessment(new Subject(UUID.randomUUID(),
                "t-" + UUID.randomUUID(), UUID.randomUUID(), LocalDateTime.parse("2020-07-14T02:13:45"),
                new BigDecimal("300.00"), "shopping_net", 36.0, -82.0), outcome, prediction, at));
        return outcome.needsReview() ? reviews.saveAndFlush(Review.openFor(assessment)) : null;
    }

    private void close(Review review, FinalDecision decision) {
        Review stored = reviews.findById(review.getId()).orElseThrow();
        stored.decide(decision, "analyste1", null, Instant.now());
        reviews.saveAndFlush(stored);
    }

    private ResultActions stats(Instant from, Instant to) throws Exception {
        var request = get(STATS).header(HttpHeaders.AUTHORIZATION, "Bearer ADMIN");
        if (from != null) {
            request = request.param("from", from.toString());
        }
        if (to != null) {
            request = request.param("to", to.toString());
        }
        return mvc.perform(request);
    }

    private static Jwt jwt(String role) {
        return Jwt.withTokenValue(role).header("alg", "RS256").subject("user").claim("roles", List.of(role))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(900)).build();
    }
}
