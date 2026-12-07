package ma.fintech.risk.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import ma.fintech.risk.domain.Assessment;
import ma.fintech.risk.domain.Assessment.Subject;
import ma.fintech.risk.domain.DecisionReason;
import ma.fintech.risk.domain.FinalDecision;
import ma.fintech.risk.domain.PolicyOutcome;
import ma.fintech.risk.domain.Prediction;
import ma.fintech.risk.domain.Review;
import ma.fintech.risk.domain.RiskDecision;
import ma.fintech.risk.domain.UncertaintyLevel;
import ma.fintech.risk.repository.AssessmentRepository;
import ma.fintech.risk.repository.ReviewRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Review queue against a real PostgreSQL (§3.7): list, read, decide, 409 on a stale or lost update,
 * {@code review.completed} written to the outbox in the same transaction. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.flyway.create-schemas=true",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "fintech.outbox.relay-interval-ms=3600000"})
@AutoConfigureMockMvc
@Import(ReviewApiTest.Containers.class)
@Testcontainers(disabledWithoutDocker = true)
class ReviewApiTest {

    private static final String REVIEWS = "/api/v1/risk/reviews";
    private static final String DECISION = REVIEWS + "/{id}/decision";
    private static final Instant T0 = Instant.parse("2026-11-20T14:03:12Z");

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
        jdbc.update("DELETE FROM outbox_events");
        jdbc.update("DELETE FROM reviews");
        jdbc.update("DELETE FROM assessments");
        given(jwtDecoder.decode(anyString())).willAnswer(call -> switch (call.<String>getArgument(0)) {
            case "ANALYSTE" -> jwt("ANALYSTE", "analyste1");
            case "ANALYSTE2" -> jwt("ANALYSTE", "analyste2");
            case "ADMIN", "SIMULATEUR" -> jwt(call.getArgument(0), "user");
            default -> throw new BadJwtException("bad signature");
        });
    }

    // ---- read

    @Test
    void listsOpenReviewsOldestFirst() throws Exception {
        Review newer = open(T0.plusSeconds(60), true);
        Review older = open(T0, false);
        Review decided = open(T0.minusSeconds(60), true);
        decide(decided.getId(), "BLOQUER", 0).andExpect(status().isOk());

        mvc.perform(get(REVIEWS).param("status", "OUVERTE").header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id").value(older.getId().toString()))
                .andExpect(jsonPath("$.content[0].assessment.reason").value("ML_INDISPONIBLE"))
                .andExpect(jsonPath("$.content[1].id").value(newer.getId().toString()))
                .andExpect(jsonPath("$.content[1].assessment.modelName").value("fraud-detector"))
                .andExpect(jsonPath("$.page.totalElements").value(2));

        mvc.perform(get(REVIEWS).header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].status").value("TRAITEE"));
    }

    @Test
    void unknownSortIsABadRequest() throws Exception {
        mvc.perform(get(REVIEWS).param("sort", "analyst,asc").header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void showsTheReviewWithItsAssessmentAndTransaction() throws Exception {
        Review review = open(T0, true);

        mvc.perform(get(REVIEWS + "/{id}", review.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OUVERTE"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.transactionId").value(review.getTransactionId().toString()))
                .andExpect(jsonPath("$.assessment.decision").value("REVUE"))
                .andExpect(jsonPath("$.assessment.reviewId").value(review.getId().toString()))
                .andExpect(jsonPath("$.transaction.amount").value(300.0))
                .andExpect(jsonPath("$.transaction.category").value("shopping_net"))
                .andExpect(jsonPath("$.transaction.transNum").value("tn-" + review.getTransactionId()))
                .andExpect(jsonPath("$.analyst").value(nullValue()))
                .andExpect(jsonPath("$.closedAt").value(nullValue()));
    }

    @Test
    void unknownReviewIsNotFound() throws Exception {
        mvc.perform(get(REVIEWS + "/{id}", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(status().isNotFound());
        decide(UUID.randomUUID(), "APPROUVER", 0).andExpect(status().isNotFound());
    }

    // ---- decide

    @Test
    void decisionClosesTheReviewAndWritesReviewCompletedToTheOutbox() throws Exception {
        Review review = open(T0, true);

        mvc.perform(post(DECISION, review.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"BLOQUER\",\"comment\":\"Montant atypique\",\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TRAITEE"))
                .andExpect(jsonPath("$.finalDecision").value("BLOQUEE"))
                .andExpect(jsonPath("$.analyst").value("analyste1"))
                .andExpect(jsonPath("$.comment").value("Montant atypique"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.closedAt").isNotEmpty());

        var event = jdbc.queryForMap("""
                SELECT event_type, aggregate_id, payload->>'actor' AS actor,
                       payload->'payload'->>'reviewId' AS review_id,
                       payload->'payload'->>'transactionId' AS transaction_id,
                       payload->'payload'->>'finalDecision' AS final_decision,
                       payload->'payload'->>'analyst' AS analyst,
                       payload->'payload'->>'comment' AS comment,
                       payload->'payload'->>'modelVersion' AS model_version,
                       payload->'payload'->>'openedAt' AS opened_at,
                       payload->'payload'->>'closedAt' AS closed_at
                FROM outbox_events""");
        assertThat(event)
                .containsEntry("event_type", "review.completed")
                .containsEntry("aggregate_id", review.getId().toString())
                .containsEntry("actor", "analyste1")
                .containsEntry("review_id", review.getId().toString())
                .containsEntry("transaction_id", review.getTransactionId().toString())
                .containsEntry("final_decision", "BLOQUEE")
                .containsEntry("analyst", "analyste1")
                .containsEntry("comment", "Montant atypique")
                .containsEntry("model_version", "fraud-detector:1")
                .containsEntry("opened_at", "2026-11-20T14:03:12Z");
        assertThat(event.get("closed_at")).isNotNull();
    }

    @Test
    void modelVersionIsNullWhenTheModelWasNotReached() throws Exception {
        Review review = open(T0, false);
        decide(review.getId(), "APPROUVER", 0).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT payload->'payload'->>'modelVersion' FROM outbox_events", String.class))
                .isNull();
    }

    @Test
    void decidingTwiceIsAConflict() throws Exception {
        Review review = open(T0, true);
        decide(review.getId(), "APPROUVER", 0).andExpect(status().isOk());

        decide(review.getId(), "BLOQUER", 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
        assertThat(jdbc.queryForObject("SELECT final_decision FROM reviews WHERE id = ?", String.class, review.getId()))
                .isEqualTo("APPROUVEE");
        assertThat(outboxRows()).isOne();
    }

    @Test
    void staleVersionIsAConflict() throws Exception {
        Review review = open(T0, true);

        decide(review.getId(), "APPROUVER", 7)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("The resource was modified by someone else. Reload it and try again."));
        assertThat(jdbc.queryForObject("SELECT status FROM reviews WHERE id = ?", String.class, review.getId()))
                .isEqualTo("OUVERTE");
        assertThat(outboxRows()).isZero();
    }

    /** A decision computed on an old copy of the row must not overwrite the one already stored. */
    @Test
    void versionColumnRejectsALostUpdate() throws Exception {
        Review review = open(T0, true);
        Review staleCopy = reviews.findById(review.getId()).orElseThrow();   // detached, version 0
        decide(review.getId(), "APPROUVER", 0).andExpect(status().isOk());   // version 1 in the database

        staleCopy.decide(FinalDecision.BLOQUEE, "analyste2", null, Instant.now());
        assertThatThrownBy(() -> reviews.saveAndFlush(staleCopy))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(jdbc.queryForObject("SELECT final_decision FROM reviews WHERE id = ?", String.class, review.getId()))
                .isEqualTo("APPROUVEE");
    }

    @Test
    void twoAnalystsDecidingAtOnceGetOneSuccessAndOneConflict() throws Exception {
        Review review = open(T0, true);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (String token : List.of("ANALYSTE", "ANALYSTE2")) {
                results.add(pool.submit(() -> {
                    start.await();
                    return mvc.perform(post(DECISION, review.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"decision\":\"BLOQUER\",\"version\":0}"))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        }
        assertThat(outboxRows()).isOne();
    }

    // ---- validation and security

    @Test
    void invalidDecisionIsABadRequest() throws Exception {
        Review review = open(T0, true);
        for (String body : List.of("{\"decision\":\"REVUE\",\"version\":0}", "{\"decision\":\"BLOQUER\"}",
                "{\"decision\":\"BLOQUER\",\"version\":0,\"comment\":\"" + "x".repeat(1001) + "\"}")) {
            mvc.perform(post(DECISION, review.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        assertThat(outboxRows()).isZero();
    }

    @Test
    void onlyAnalystsReadAndDecide() throws Exception {
        Review review = open(T0, true);
        for (String role : List.of("ADMIN", "SIMULATEUR")) {
            mvc.perform(get(REVIEWS).header(HttpHeaders.AUTHORIZATION, "Bearer " + role))
                    .andExpect(status().isForbidden());
            mvc.perform(get(REVIEWS + "/{id}", review.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer " + role))
                    .andExpect(status().isForbidden());
            mvc.perform(post(DECISION, review.getId()).header(HttpHeaders.AUTHORIZATION, "Bearer " + role)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"BLOQUER\",\"version\":0}"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get(REVIEWS)).andExpect(status().isUnauthorized());
        assertThat(outboxRows()).isZero();
    }

    // ---- helpers

    /** A REVUE assessment and its open review, opened at {@code openedAt}. */
    private Review open(Instant openedAt, boolean modelReached) {
        UUID transaction = UUID.randomUUID();
        Subject subject = new Subject(transaction, "tn-" + transaction, UUID.randomUUID(),
                LocalDateTime.parse("2020-07-14T02:13:45"), new BigDecimal("300.00"), "shopping_net", 36.0, -82.0);
        PolicyOutcome outcome = new PolicyOutcome(RiskDecision.REVUE,
                modelReached ? DecisionReason.MODELE_INCERTAIN : DecisionReason.ML_INDISPONIBLE);
        Prediction prediction = modelReached ? new Prediction(0.45, List.of(0, 1), 0.85, UncertaintyLevel.ELEVEE, 0.02,
                "fraud-detector", "1", 2.5) : null;
        Assessment assessment = assessments.saveAndFlush(new Assessment(subject, outcome, prediction, openedAt));
        return reviews.saveAndFlush(Review.openFor(assessment));
    }

    private ResultActions decide(UUID id, String decision, long version) throws Exception {
        return mvc.perform(post(DECISION, id).header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"" + decision + "\",\"version\":" + version + "}"));
    }

    private Integer outboxRows() {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events", Integer.class);
    }

    private static Jwt jwt(String role, String username) {
        return Jwt.withTokenValue(role).header("alg", "RS256").subject("user-" + username)
                .claim("preferred_username", username).claim("roles", List.of(role))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(900)).build();
    }
}
