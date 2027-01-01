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

import io.micrometer.core.instrument.MeterRegistry;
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
import ma.fintech.risk.service.FeedbackMatchingJob;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Label feedback against a real PostgreSQL (§5.9): whatever the arrival order, each label is matched and
 * counted once. The job never fires by itself here; tests call it. Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.flyway.create-schemas=true",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "fintech.outbox.relay-interval-ms=3600000",
        "risk.feedback.interval-ms=3600000",
        "risk.feedback.batch-size=2"})
@AutoConfigureMockMvc
@Import(FeedbackApiTest.Containers.class)
@Testcontainers(disabledWithoutDocker = true)
class FeedbackApiTest {

    private static final String FEEDBACK = "/api/v1/risk/feedback";
    private static final String LABELS = "/internal/risk/labels";
    private static final String REVUE_FRAUD = "risk.feedback|decision=REVUE|truth=1";
    private static final String APPROUVER_FRAUD = "risk.feedback|decision=APPROUVER|truth=1";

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
    @Autowired MeterRegistry meters;
    @Autowired AssessmentRepository assessments;
    @Autowired ReviewRepository reviews;
    @Autowired FeedbackMatchingJob job;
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

    // ---- matching and counting

    @Test
    void labelIsMatchedWithItsAssessmentAndCounted() throws Exception {
        assess("t1", List.of(0));
        double before = count(APPROUVER_FRAUD);

        send("t1", true).andExpect(status().isAccepted());
        job.run();

        assertThat(count(APPROUVER_FRAUD) - before).isOne();
    }

    @Test
    void labelArrivingBeforeItsAssessmentIsMatchedLater() throws Exception {
        double before = count(APPROUVER_FRAUD);
        send("t1", true).andExpect(status().isAccepted());
        job.run();
        assertThat(count(APPROUVER_FRAUD) - before).isZero();

        assess("t1", List.of(0));
        job.run();
        assertThat(count(APPROUVER_FRAUD) - before).isOne();
    }

    @Test
    void replayIsAcceptedButTheFirstLabelWinsAndCountsOnce() throws Exception {
        assess("t1", List.of(0));
        double fraud = count(APPROUVER_FRAUD);
        double legit = count("risk.feedback|decision=APPROUVER|truth=0");

        send("t1", true).andExpect(status().isAccepted());
        send("t1", false).andExpect(status().isAccepted());
        job.run();
        send("t1", false).andExpect(status().isAccepted());
        job.run();

        assertThat(count(APPROUVER_FRAUD) - fraud).isOne();
        assertThat(count("risk.feedback|decision=APPROUVER|truth=0") - legit).isZero();
    }

    /** Two replicas at once, batches of 2: nothing lost, nothing counted twice. */
    @Test
    void concurrentRunsCountEachLabelOnce() throws Exception {
        int labels = 41;
        for (int i = 0; i < labels; i++) {
            Review review = assess("t" + i, List.of(0, 1));
            close(review, FinalDecision.BLOQUEE);
            send("t" + i, true);
        }
        double matched = count(REVUE_FRAUD);
        double agreed = count("risk.review.agreement|analyst_decision=BLOQUEE|truth=1");

        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> runs = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                runs.add(pool.submit(() -> {
                    start.await();
                    job.run();
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> run : runs) {
                run.get();
            }
        }
        job.run();   // a run may stop early on rows another one had locked

        assertThat(count(REVUE_FRAUD) - matched).isEqualTo(labels);
        assertThat(count("risk.review.agreement|analyst_decision=BLOQUEE|truth=1") - agreed).isEqualTo(labels);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void analystIsComparedWithTheTruthWhateverComesFirst(boolean labelFirst) throws Exception {
        String metric = "risk.review.agreement|analyst_decision=APPROUVEE|truth=1";
        double before = count(metric);
        Review review = assess("t1", List.of(0, 1));

        if (labelFirst) {
            send("t1", true);
        } else {
            close(review, FinalDecision.APPROUVEE);
        }
        job.run();
        assertThat(count(metric) - before).isZero();

        if (labelFirst) {
            close(review, FinalDecision.APPROUVEE);
        } else {
            send("t1", true);
        }
        job.run();
        job.run();
        assertThat(count(metric) - before).isOne();
    }

    // ---- labels

    @Test
    void servesChargebacksAndAnalystDecisions() throws Exception {
        Review review = assess("t1", List.of(0, 1));
        close(review, FinalDecision.BLOQUEE);
        assess("t2", null);
        send("t2", false);
        send("unknown", true);   // no assessment: not a usable label
        job.run();

        labels(null, 0, 20)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].transNum").value("t1"))
                .andExpect(jsonPath("$.content[0].transactionId").value(review.getTransactionId().toString()))
                .andExpect(jsonPath("$.content[0].source").value("ANALYSTE"))
                .andExpect(jsonPath("$.content[0].truth").value(1))
                .andExpect(jsonPath("$.content[0].decision").value("REVUE"))
                .andExpect(jsonPath("$.content[0].predictionSet", contains(0, 1)))
                .andExpect(jsonPath("$.content[0].fraudProbability").value(0.45))
                .andExpect(jsonPath("$.content[0].modelVersion").value("1"))
                .andExpect(jsonPath("$.content[0].labelledAt").isNotEmpty())
                .andExpect(jsonPath("$.content[1].transNum").value("t2"))
                .andExpect(jsonPath("$.content[1].source").value("CHARGEBACK"))
                .andExpect(jsonPath("$.content[1].truth").value(0))
                .andExpect(jsonPath("$.content[1].predictionSet").value(nullValue()))
                .andExpect(jsonPath("$.content[1].fraudProbability").value(nullValue()));
    }

    /** A label received before the last pull but matched after it must still be returned. */
    @Test
    void sinceDoesNotMissALabelMatchedLate() throws Exception {
        send("t1", true);
        jdbc.update("UPDATE feedback SET received_at = now() - interval '1 hour'");
        Instant lastPull = Instant.now();
        labels(lastPull, 0, 20).andExpect(jsonPath("$.page.totalElements").value(0));

        assess("t1", List.of(0));
        job.run();

        labels(lastPull, 0, 20).andExpect(jsonPath("$.content[0].transNum").value("t1"));
        labels(Instant.now().plusSeconds(60), 0, 20).andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void labelsArePaged() throws Exception {
        for (int i = 0; i < 5; i++) {
            assess("t" + i, List.of(0));
            send("t" + i, false);
        }
        job.run();

        List<String> seen = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            String body = labels(null, page, 2)
                    .andExpect(jsonPath("$.page.totalElements").value(5))
                    .andExpect(jsonPath("$.page.totalPages").value(3))
                    .andReturn().getResponse().getContentAsString();
            seen.addAll(com.jayway.jsonpath.JsonPath.<List<String>>read(body, "$.content[*].transNum"));
        }
        assertThat(seen).containsExactlyInAnyOrder("t0", "t1", "t2", "t3", "t4");
    }

    // ---- validation and security

    @Test
    void invalidRequestsAreBadRequests() throws Exception {
        for (String body : List.of("{}", "{\"transNum\":\"t1\"}", "{\"isFraud\":true}",
                "{\"transNum\":\" \",\"isFraud\":true}",
                "{\"transNum\":\"" + "x".repeat(65) + "\",\"isFraud\":true}",
                "{\"transNum\":\"t1\",\"isFraud\":true,\"reportedAt\":\"yesterday\"}")) {
            send("SIMULATEUR", body).andExpect(status().isBadRequest());
        }
        mvc.perform(get(LABELS).param("since", "yesterday").header(HttpHeaders.AUTHORIZATION, "Bearer ADMIN"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM feedback", Integer.class)).isZero();
    }

    @Test
    void onlyTheSimulatorSendsLabels() throws Exception {
        String body = "{\"transNum\":\"t1\",\"isFraud\":true}";
        send("ADMIN", body).andExpect(status().isForbidden());
        send("ANALYSTE", body).andExpect(status().isForbidden());
        mvc.perform(post(FEEDBACK).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(FEEDBACK).header(HttpHeaders.AUTHORIZATION, "Bearer SIMULATEUR"))
                .andExpect(status().isForbidden());
        mvc.perform(get(LABELS)).andExpect(status().isUnauthorized());
    }

    // ---- helpers

    /** An assessment made from {@code set} (null: model not reached) and the review it opens, if any. */
    private Review assess(String transNum, List<Integer> set) {
        PolicyOutcome outcome = set == null ? DecisionPolicy.ML_UNAVAILABLE : DecisionPolicy.decide(set);
        Prediction prediction = set == null ? null
                : new Prediction(0.45, set, 0.85, UncertaintyLevel.ELEVEE, 0.02, "fraud-detector", "1", 2.5);
        Assessment assessment = assessments.saveAndFlush(new Assessment(new Subject(UUID.randomUUID(), transNum,
                UUID.randomUUID(), LocalDateTime.parse("2020-07-14T02:13:45"), new BigDecimal("300.00"),
                "shopping_net", 36.0, -82.0), outcome, prediction, Instant.now()));
        return outcome.needsReview() ? reviews.saveAndFlush(Review.openFor(assessment)) : null;
    }

    private void close(Review review, FinalDecision decision) {
        Review stored = reviews.findById(review.getId()).orElseThrow();
        stored.decide(decision, "analyste1", null, Instant.now());
        reviews.saveAndFlush(stored);
    }

    private ResultActions send(String transNum, boolean fraud) throws Exception {
        return send("SIMULATEUR", "{\"transNum\":\"" + transNum + "\",\"isFraud\":" + fraud
                + ",\"reportedAt\":\"2026-12-19T10:00:00Z\"}");
    }

    private ResultActions send(String role, String body) throws Exception {
        return mvc.perform(post(FEEDBACK).header(HttpHeaders.AUTHORIZATION, "Bearer " + role)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions labels(Instant since, int page, int size) throws Exception {
        var request = get(LABELS).param("page", "" + page).param("size", "" + size)
                .header(HttpHeaders.AUTHORIZATION, "Bearer ADMIN");
        return mvc.perform(since == null ? request : request.param("since", since.toString()));
    }

    /** @param series {@code name|tag=value|tag=value} */
    private double count(String series) {
        String[] parts = series.split("\\|");
        var search = meters.get(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            String[] tag = parts[i].split("=");
            search = search.tag(tag[0], tag[1]);
        }
        return search.counter().count();
    }

    private static Jwt jwt(String role) {
        return Jwt.withTokenValue(role).header("alg", "RS256").subject("user").claim("roles", List.of(role))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(900)).build();
    }
}
