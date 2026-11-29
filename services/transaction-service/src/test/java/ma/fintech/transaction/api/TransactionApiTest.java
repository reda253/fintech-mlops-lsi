package ma.fintech.transaction.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.jayway.jsonpath.JsonPath;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import ma.fintech.transaction.domain.Transaction;
import ma.fintech.transaction.repository.TransactionRepository;
import ma.fintech.transaction.service.ReevaluationJob;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * transaction-service against a real PostgreSQL (Flyway, Hibernate validate), with customer-, risk-
 * and auth-service stubbed by WireMock. No broker: outbox rows are checked in the database (the relay
 * is tested in common). Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.flyway.create-schemas=true",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "fintech.outbox.relay-interval-ms=3600000",
        "transaction.reevaluation.interval-ms=3600000",
        "transaction.reevaluation.min-age=0s",
        "transaction.risk-circuit-breaker.sliding-window-size=4",
        "transaction.risk-circuit-breaker.minimum-number-of-calls=4",
        "transaction.service-account.username=svc-transaction",
        "transaction.service-account.password=test-password"})
@AutoConfigureMockMvc
@Import(TransactionApiTest.Containers.class)
@Testcontainers(disabledWithoutDocker = true)
class TransactionApiTest {

    private static final String CARD = "4613314721966";
    private static final String CUSTOMER = "8c3a8f1e-3f7a-4b62-9a43-1d2f6a4c9e01";
    private static final String LOOKUP = "/internal/customers/lookup";
    private static final String ASSESS = "/internal/risk/assess";
    private static final String LOGIN = "/api/v1/auth/login";

    static final WireMockServer downstream = new WireMockServer(options().dynamicPort());

    static {
        downstream.start();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:16-alpine");
        }
    }

    @DynamicPropertySource
    static void downstreamUrls(DynamicPropertyRegistry registry) {
        for (String client : List.of("customer", "risk", "auth")) {
            registry.add("transaction.clients." + client + ".base-url", downstream::baseUrl);
        }
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    @Autowired MockMvc mvc;
    @Autowired TransactionRepository transactions;
    @Autowired JdbcTemplate jdbc;
    @Autowired ReevaluationJob job;
    @Autowired CircuitBreaker riskCircuitBreaker;
    @MockitoBean JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        downstream.resetAll();
        riskCircuitBreaker.reset();
        jdbc.update("DELETE FROM outbox_events");
        transactions.deleteAll();
        given(jwtDecoder.decode(anyString())).willAnswer(call -> switch (call.<String>getArgument(0)) {
            case "ADMIN", "ANALYSTE", "SIMULATEUR" -> jwt(call.getArgument(0));
            default -> throw new BadJwtException("bad signature");
        });
        downstream.stubFor(post(urlEqualTo(LOOKUP))
                .willReturn(okJson("{\"customerId\":\"" + CUSTOMER + "\",\"cardLast4\":\"1966\"}")));
    }

    // ---- POST: decisions

    @ParameterizedTest
    @CsvSource({
            "APPROUVER, MODELE_CONFIANT,  APPROUVEE, transaction.decided.approved",
            "REVUE,     MODELE_INCERTAIN, EN_REVUE,  transaction.decided.review",
            "BLOQUER,   MODELE_CONFIANT,  BLOQUEE,   transaction.decided.blocked"})
    void decidedTransactionIs201WithItsEvent(String decision, String reason, String status, String eventType)
            throws Exception {
        stubRisk(decision, reason);
        String correlationId = UUID.randomUUID().toString();

        String body = create("SIMULATEUR", "tn-1", correlationId)
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, org.hamcrest.Matchers.startsWith("/api/v1/transactions/")))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.decisionSource").value("AUTO"))
                .andExpect(jsonPath("$.customerId").value(CUSTOMER))
                .andExpect(jsonPath("$.cardLast4").value("1966"))
                .andExpect(jsonPath("$.transDateTime").value("2020-07-14T02:13:45"))
                .andExpect(jsonPath("$.risk.decision").value(decision))
                .andExpect(jsonPath("$.risk.modelVersion").value("fraud-detector:8"))
                .andExpect(jsonPath("$.cardNumber").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(CARD);

        // The caller's token and correlation id reach risk-service; the card number does not.
        downstream.verify(1, postRequestedFor(urlEqualTo(ASSESS))
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo("Bearer SIMULATEUR"))
                .withHeader("X-Correlation-Id", equalTo(correlationId))
                .withRequestBody(containing("\"transNum\":\"tn-1\"")));
        assertThat(downstream.findAll(postRequestedFor(urlEqualTo(ASSESS))).getFirst().getBodyAsString())
                .doesNotContain(CARD);

        List<Map<String, Object>> events = jdbc.queryForList(
                "SELECT event_type, payload::text AS payload FROM outbox_events");
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event).containsEntry("event_type", eventType);
            String payload = (String) event.get("payload");
            assertThat(JsonPath.<String>read(payload, "$.correlationId")).isEqualTo(correlationId);
            assertThat(JsonPath.<String>read(payload, "$.payload.status")).isEqualTo(status);
            assertThat(JsonPath.<String>read(payload, "$.payload.modelVersion")).isEqualTo("fraud-detector:8");
        });
    }

    @Test
    void cardNumberIsNeverStored() throws Exception {
        stubRisk("APPROUVER", "MODELE_CONFIANT");
        create("SIMULATEUR", "tn-1", null).andExpect(status().isCreated());

        String row = jdbc.queryForObject("SELECT t::text FROM transactions t", String.class);
        String outbox = jdbc.queryForObject("SELECT payload::text FROM outbox_events", String.class);
        assertThat(row).doesNotContain(CARD).contains("1966");
        assertThat(outbox).doesNotContain(CARD);
    }

    // ---- POST: idempotency on transNum

    @Test
    void sameTransNumReturnsTheOriginalWith200AndCreatesNothing() throws Exception {
        stubRisk("APPROUVER", "MODELE_CONFIANT");
        String first = create("SIMULATEUR", "tn-dup", null).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        create("SIMULATEUR", "tn-dup", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(JsonPath.<String>read(first, "$.id")))
                .andExpect(jsonPath("$.status").value("APPROUVEE"));

        assertThat(transactions.count()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Long.class)).isEqualTo(1);
        downstream.verify(1, postRequestedFor(urlEqualTo(ASSESS)));
    }

    // ---- POST: card lookup failures

    @Test
    void unknownCardIs422AndStoresNothing() throws Exception {
        downstream.stubFor(post(urlEqualTo(LOOKUP)).willReturn(notFound()));

        // A card never looked up before: results are cached, failures are not.
        create("SIMULATEUR", "tn-1", null, "4000000000000001")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.status").value(422));
        assertThat(transactions.count()).isZero();
    }

    @Test
    void customerServiceDownIs503AndStoresNothing() throws Exception {
        downstream.stubFor(post(urlEqualTo(LOOKUP)).willReturn(serverError()));

        create("SIMULATEUR", "tn-1", null, "4000000000000002").andExpect(status().isServiceUnavailable());
        assertThat(transactions.count()).isZero();

        // Failures are not cached: once customer-service is back the same card resolves.
        downstream.stubFor(post(urlEqualTo(LOOKUP))
                .willReturn(okJson("{\"customerId\":\"" + CUSTOMER + "\",\"cardLast4\":\"0002\"}")));
        stubRisk("APPROUVER", "MODELE_CONFIANT");
        create("SIMULATEUR", "tn-1", null, "4000000000000002").andExpect(status().isCreated())
                .andExpect(jsonPath("$.cardLast4").value("0002"));
    }

    // ---- POST: risk-service failures (§3.6) and the re-evaluation job

    @Test
    void riskDownIs202EnAttenteThenTheJobDecidesIt() throws Exception {
        downstream.stubFor(post(urlEqualTo(ASSESS)).willReturn(serverError()));
        String correlationId = UUID.randomUUID().toString();

        String body = create("SIMULATEUR", "tn-pending", correlationId)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.decisionSource").isEmpty())
                .andExpect(jsonPath("$.risk").isEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events", Long.class)).isZero();

        // risk is back: the job (no caller, so the service account's token) decides the transaction.
        downstream.stubFor(post(urlEqualTo(LOGIN))
                .willReturn(okJson("{\"accessToken\":\"service-token\",\"refreshToken\":\"r\",\"tokenType\":\"Bearer\","
                        + "\"expiresIn\":900,\"refreshExpiresIn\":604800}")));
        stubRisk("BLOQUER", "MODELE_CONFIANT");

        assertThat(job.reevaluatePending()).isEqualTo(1);

        mvc.perform(as("ANALYSTE", get("/api/v1/transactions/" + JsonPath.<String>read(body, "$.id"))))
                .andExpect(jsonPath("$.status").value("BLOQUEE"))
                .andExpect(jsonPath("$.decisionSource").value("AUTO"));
        downstream.verify(postRequestedFor(urlEqualTo(LOGIN)).withRequestBody(containing("svc-transaction")));
        downstream.verify(postRequestedFor(urlEqualTo(ASSESS))
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo("Bearer service-token"))
                .withHeader("X-Correlation-Id", equalTo(correlationId)));
        String event = jdbc.queryForObject("SELECT payload::text FROM outbox_events", String.class);
        assertThat(JsonPath.<String>read(event, "$.type")).isEqualTo("transaction.decided.blocked");
        assertThat(JsonPath.<String>read(event, "$.correlationId")).isEqualTo(correlationId);
        assertThat(JsonPath.<String>read(event, "$.actor")).isEqualTo("system");

        // Nothing left: a second tick finds no EN_ATTENTE row.
        assertThat(job.reevaluatePending()).isZero();
    }

    @Test
    void riskSlowerThanTwoSecondsIs202() throws Exception {
        downstream.stubFor(assess().willReturn(okJson(assessment("APPROUVER", "MODELE_CONFIANT")).withFixedDelay(2_500)));

        create("SIMULATEUR", "tn-slow", null)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"));
    }

    @Test
    void circuitOpensAfterRepeatedFailuresAndStopsCallingRisk() throws Exception {
        downstream.stubFor(post(urlEqualTo(ASSESS)).willReturn(serverError()));

        for (int i = 0; i < 6; i++) {
            create("SIMULATEUR", "tn-cb-" + i, null).andExpect(status().isAccepted());
        }

        assertThat(riskCircuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        downstream.verify(4, postRequestedFor(urlEqualTo(ASSESS)));
        assertThat(job.reevaluatePending()).isZero();
        downstream.verify(4, postRequestedFor(urlEqualTo(ASSESS)));
    }

    // ---- validation

    @Test
    void invalidBodyIs400WithTheFields() throws Exception {
        mvc.perform(as("SIMULATEUR", org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/transactions"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("tn-1").replace(CARD, "12ab").replace("842.17", "1.234")
                                .replace("shopping_net", "SHOPPING")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(org.hamcrest.Matchers.containsInAnyOrder(
                        "cardNumber", "amount", "category")));
        assertThat(transactions.count()).isZero();
        downstream.verify(0, postRequestedFor(urlEqualTo(LOOKUP)));
    }

    // ---- GET: filters, paging, sort

    @Test
    void listFiltersOnStatusCustomerPeriodAndAmount() throws Exception {
        UUID other = UUID.randomUUID();
        save("a", UUID.fromString(CUSTOMER), "2020-07-14T10:00:00", "10.00");
        save("b", UUID.fromString(CUSTOMER), "2020-07-15T10:00:00", "300.00");
        save("c", other, "2020-07-16T10:00:00", "900.00");

        mvc.perform(as("ANALYSTE", get("/api/v1/transactions")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.page.totalElements").value(3));
        mvc.perform(as("ANALYSTE", get("/api/v1/transactions").param("customerId", CUSTOMER)))
                .andExpect(jsonPath("$.content[*].transNum").value(org.hamcrest.Matchers.containsInAnyOrder("a", "b")));
        mvc.perform(as("ADMIN", get("/api/v1/transactions")
                        .param("from", "2020-07-15T10:00:00").param("to", "2020-07-16T10:00:00")))
                .andExpect(jsonPath("$.content[*].transNum").value(contains("b")));
        mvc.perform(as("ADMIN", get("/api/v1/transactions").param("minAmount", "100").param("maxAmount", "900")
                        .param("sort", "amount,desc")))
                .andExpect(jsonPath("$.content[*].transNum").value(contains("c", "b")));
        mvc.perform(as("ADMIN", get("/api/v1/transactions").param("status", "EN_ATTENTE").param("size", "2")))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.page.totalPages").value(2));
        mvc.perform(as("ADMIN", get("/api/v1/transactions").param("status", "BLOQUEE")))
                .andExpect(jsonPath("$.content", hasSize(0)));
    }

    @Test
    void badSortOrDateIs400() throws Exception {
        mvc.perform(as("ADMIN", get("/api/v1/transactions").param("sort", "merchant"))).andExpect(status().isBadRequest());
        mvc.perform(as("ADMIN", get("/api/v1/transactions").param("from", "yesterday"))).andExpect(status().isBadRequest());
    }

    @Test
    void unknownIdIs404() throws Exception {
        mvc.perform(as("ANALYSTE", get("/api/v1/transactions/" + UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    // ---- security (role matrix, contracts/gateway-routes.md)

    @Test
    void rolesFollowTheMatrix() throws Exception {
        stubRisk("APPROUVER", "MODELE_CONFIANT");
        mvc.perform(get("/api/v1/transactions")).andExpect(status().isUnauthorized());
        mvc.perform(as("SIMULATEUR", get("/api/v1/transactions"))).andExpect(status().isForbidden());
        create("ANALYSTE", "tn-1", null).andExpect(status().isForbidden());
        create("ADMIN", "tn-1", null).andExpect(status().isForbidden());
        create("SIMULATEUR", "tn-1", null).andExpect(status().isCreated());
    }

    // ---- helpers

    private void save(String transNum, UUID customerId, String dateTime, String amount) {
        transactions.save(Transaction.pending(transNum, customerId, "1966", LocalDateTime.parse(dateTime),
                new BigDecimal(amount), "shopping_net", "fraud_Kirlin", 33.98, -80.93, null));
    }

    private void stubRisk(String decision, String reason) {
        downstream.stubFor(assess().willReturn(okJson(assessment(decision, reason))));
    }

    private static MappingBuilder assess() {
        return post(urlEqualTo(ASSESS));
    }

    private static String assessment(String decision, String reason) {
        String set = switch (decision) {
            case "APPROUVER" -> "[0]";
            case "BLOQUER" -> "[1]";
            default -> "[0,1]";
        };
        String review = "REVUE".equals(decision) ? "\"" + UUID.randomUUID() + "\"" : "null";
        return """
                {"id":"%s","transactionId":"%s","decision":"%s","reason":"%s","fraudProbability":0.42,
                 "predictionSet":%s,"uncertainty":0.3,"uncertaintyLevel":"FAIBLE","alpha":0.05,
                 "modelName":"fraud-detector","modelVersion":"8","mlLatencyMs":12,"reviewId":%s,
                 "assessedAt":"2026-11-29T10:00:00Z"}""".formatted(UUID.randomUUID(), UUID.randomUUID(), decision,
                reason, set, review);
    }

    private ResultActions create(String role, String transNum, String correlationId) throws Exception {
        return create(role, transNum, correlationId, CARD);
    }

    private ResultActions create(String role, String transNum, String correlationId, String card) throws Exception {
        MockHttpServletRequestBuilder request = as(role, org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/v1/transactions"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(transNum).replace(CARD, card));
        if (correlationId != null) {
            request.header("X-Correlation-Id", correlationId);
        }
        return mvc.perform(request);
    }

    private static String json(String transNum) {
        return """
                {"transNum":"%s","cardNumber":"%s","transDateTime":"2020-07-14T02:13:45","amount":842.17,
                 "category":"shopping_net","merchant":"fraud_Kirlin and Sons","merchLat":33.986391,
                 "merchLong":-81.200714}""".formatted(transNum, CARD);
    }

    private static MockHttpServletRequestBuilder as(String role, MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + role);
    }

    private static Jwt jwt(String role) {
        return Jwt.withTokenValue(role)
                .header("alg", "RS256")
                .subject("user-1")
                .claim("roles", List.of(role))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(900))
                .build();
    }
}
