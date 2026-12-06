package ma.fintech.risk.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.jayway.jsonpath.JsonPath;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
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
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * risk-service against a real PostgreSQL (Flyway, Hibernate validate), with customer-service and
 * ml-service stubbed by WireMock. The ml stubs follow ml-service {@code MODEL_MODE=mock}
 * (amount &gt; 500 -&gt; [1], 200..500 -&gt; [0,1], else [0]). Skipped without Docker.
 */
@SpringBootTest(properties = {
        "spring.flyway.create-schemas=true",
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "fintech.outbox.relay-interval-ms=3600000",
        "risk.circuit-breaker.sliding-window-size=4",
        "risk.circuit-breaker.minimum-number-of-calls=4"})
@AutoConfigureMockMvc
@Import(AssessApiTest.Containers.class)
@Testcontainers(disabledWithoutDocker = true)
class AssessApiTest {

    private static final String ASSESS = "/internal/risk/assess";
    private static final String PREDICT = "/predict";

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
        registry.add("risk.clients.customer.base-url", downstream::baseUrl);
        registry.add("risk.clients.ml.base-url", downstream::baseUrl);
    }

    @AfterAll
    static void stopDownstream() {
        downstream.stop();
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CircuitBreaker mlCircuitBreaker;
    @Autowired CircuitBreaker customerCircuitBreaker;
    @MockitoBean JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        downstream.resetAll();
        mlCircuitBreaker.reset();
        customerCircuitBreaker.reset();
        jdbc.update("DELETE FROM reviews");
        jdbc.update("DELETE FROM assessments");
        given(jwtDecoder.decode(anyString())).willAnswer(call -> switch (call.<String>getArgument(0)) {
            case "ADMIN", "ANALYSTE", "SIMULATEUR" -> jwt(call.getArgument(0));
            default -> throw new BadJwtException("bad signature");
        });
    }

    // ---- decisions

    @ParameterizedTest
    @CsvSource({
            "50.00,  '[0]',   APPROUVER, MODELE_CONFIANT,  false",
            "300.00, '[0,1]', REVUE,     MODELE_INCERTAIN, true",
            "900.00, '[1]',   BLOQUER,   MODELE_CONFIANT,  false",
            "250.00, '[]',    REVUE,     MODELE_INCERTAIN, true"})
    void appliesThePolicyToTheConformalSet(String amount, String set, String decision, String reason,
                                           boolean review) throws Exception {
        UUID customer = stubProfile();
        downstream.stubFor(WireMock.post(urlEqualTo(PREDICT)).willReturn(okJson(prediction(set))));

        String body = assess(UUID.randomUUID(), customer, amount, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value(decision))
                .andExpect(jsonPath("$.reason").value(reason))
                .andExpect(jsonPath("$.fraudProbability").value(0.45))
                .andExpect(jsonPath("$.uncertaintyLevel").value("ELEVEE"))
                .andExpect(jsonPath("$.alpha").value(0.02))
                .andExpect(jsonPath("$.modelName").value("fraud-detector"))
                .andExpect(jsonPath("$.modelVersion").value("1"))
                .andExpect(jsonPath("$.mlLatencyMs").value(notNullValue()))
                .andExpect(jsonPath("$.assessedAt").value(notNullValue()))
                .andExpect(jsonPath("$.reviewId").value(review ? notNullValue() : nullValue()))
                .andReturn().getResponse().getContentAsString();

        UUID id = UUID.fromString(JsonPath.read(body, "$.id"));
        assertThat(jdbc.queryForObject("SELECT decision FROM assessments WHERE id = ?", String.class, id))
                .isEqualTo(decision);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reviews WHERE assessment_id = ? AND status = 'OUVERTE'",
                Integer.class, id)).isEqualTo(review ? 1 : 0);
    }

    @Test
    void emptySetIsStoredAsEmpty() throws Exception {
        UUID customer = stubProfile();
        downstream.stubFor(WireMock.post(urlEqualTo(PREDICT)).willReturn(okJson(prediction("[]"))));

        assess(UUID.randomUUID(), customer, "250.00", null)
                .andExpect(jsonPath("$.predictionSet", empty()));
    }

    @Test
    void sendsRawFieldsAndTheCorrelationIdToTheModel() throws Exception {
        UUID customer = stubProfile();
        UUID transaction = UUID.randomUUID();
        String correlation = UUID.randomUUID().toString();
        downstream.stubFor(WireMock.post(urlEqualTo(PREDICT)).willReturn(okJson(prediction("[0]"))));

        assess(transaction, customer, "50.00", correlation)
                .andExpect(jsonPath("$.predictionSet", contains(0)));

        downstream.verify(postRequestedFor(urlEqualTo(PREDICT))
                .withHeader("X-Correlation-Id", equalTo(correlation))
                .withRequestBody(matchingJsonPath("$.transaction_id", equalTo(transaction.toString())))
                .withRequestBody(matchingJsonPath("$.trans_datetime", equalTo("2020-07-14T02:13:45")))
                .withRequestBody(matchingJsonPath("$.customer.city_pop", equalTo("4154")))
                .withRequestBody(matchingJsonPath("$.customer.gender", equalTo("M"))));
    }

    // ---- fail-safe

    @Test
    void mlDownGoesToReviewWithoutModelFields() throws Exception {
        UUID customer = stubProfile();
        downstream.stubFor(WireMock.post(urlEqualTo(PREDICT)).willReturn(aResponse().withStatus(503)));

        assess(UUID.randomUUID(), customer, "50.00", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("REVUE"))
                .andExpect(jsonPath("$.reason").value("ML_INDISPONIBLE"))
                .andExpect(jsonPath("$.fraudProbability").value(nullValue()))
                .andExpect(jsonPath("$.predictionSet").value(nullValue()))
                .andExpect(jsonPath("$.modelVersion").value(nullValue()))
                .andExpect(jsonPath("$.reviewId").value(notNullValue()));
    }

    @Test
    void openCircuitGoesToReviewWithoutCallingTheModel() throws Exception {
        UUID customer = stubProfile();
        downstream.stubFor(WireMock.post(urlEqualTo(PREDICT)).willReturn(serverError()));
        for (int i = 0; i < 4; i++) {
            assess(UUID.randomUUID(), customer, "50.00", null);
        }
        assertThat(mlCircuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        assess(UUID.randomUUID(), customer, "50.00", null)
                .andExpect(jsonPath("$.reason").value("ML_INDISPONIBLE"));
        downstream.verify(4, postRequestedFor(urlEqualTo(PREDICT)));
    }

    @Test
    void unknownCustomerGoesToReviewWithoutCallingTheModel() throws Exception {
        UUID customer = UUID.randomUUID();
        downstream.stubFor(WireMock.get(urlEqualTo(profilePath(customer))).willReturn(notFound()));

        assess(UUID.randomUUID(), customer, "50.00", null)
                .andExpect(jsonPath("$.decision").value("REVUE"))
                .andExpect(jsonPath("$.reason").value("CLIENT_INDISPONIBLE"))
                .andExpect(jsonPath("$.reviewId").value(notNullValue()));
        downstream.verify(0, postRequestedFor(urlEqualTo(PREDICT)));
    }

    @Test
    void cachedProfileKeepsDecidingWhenCustomerServiceIsDown() throws Exception {
        UUID customer = stubProfile();
        downstream.stubFor(WireMock.post(urlEqualTo(PREDICT)).willReturn(okJson(prediction("[0]"))));
        assess(UUID.randomUUID(), customer, "50.00", null).andExpect(jsonPath("$.decision").value("APPROUVER"));

        downstream.stubFor(WireMock.get(urlEqualTo(profilePath(customer))).willReturn(serverError()));
        assess(UUID.randomUUID(), customer, "50.00", null).andExpect(jsonPath("$.decision").value("APPROUVER"));
    }

    // ---- idempotency

    @Test
    void secondCallReturnsTheStoredAssessment() throws Exception {
        UUID customer = stubProfile();
        UUID transaction = UUID.randomUUID();
        downstream.stubFor(WireMock.post(urlEqualTo(PREDICT)).willReturn(okJson(prediction("[0,1]"))));

        String first = assess(transaction, customer, "300.00", null).andReturn().getResponse().getContentAsString();
        String second = assess(transaction, customer, "300.00", null).andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(second, "$.id")).isEqualTo(JsonPath.read(first, "$.id"));
        assertThat(JsonPath.<String>read(second, "$.reviewId")).isEqualTo(JsonPath.read(first, "$.reviewId"));
        downstream.verify(1, postRequestedFor(urlEqualTo(PREDICT)));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reviews", Integer.class)).isOne();
    }

    // ---- validation and security

    @Test
    void invalidRequestIsRejected() throws Exception {
        mvc.perform(post(ASSESS).header(HttpHeaders.AUTHORIZATION, "Bearer SIMULATEUR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + UUID.randomUUID() + "\",\"transNum\":\"t\","
                                + "\"customerId\":\"" + UUID.randomUUID() + "\",\"transDateTime\":\"2020-07-14T02:13:45\","
                                + "\"amount\":-5,\"category\":\"casino\",\"merchLat\":36.0,\"merchLong\":-81.0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void assessRequiresAToken() throws Exception {
        mvc.perform(post(ASSESS).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void assessmentIsReadableByAnalystsAndAdmins() throws Exception {
        UUID customer = stubProfile();
        UUID transaction = UUID.randomUUID();
        downstream.stubFor(WireMock.post(urlEqualTo(PREDICT)).willReturn(okJson(prediction("[1]"))));
        assess(transaction, customer, "900.00", null);

        for (String role : List.of("ANALYSTE", "ADMIN")) {
            mvc.perform(get("/api/v1/risk/assessments/{id}", transaction)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + role))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.transactionId").value(transaction.toString()))
                    .andExpect(jsonPath("$.decision").value("BLOQUER"));
        }
        mvc.perform(get("/api/v1/risk/assessments/{id}", transaction)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer SIMULATEUR"))
                .andExpect(status().isForbidden());
    }

    @Test
    void unknownAssessmentIsNotFound() throws Exception {
        mvc.perform(get("/api/v1/risk/assessments/{id}", UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer ANALYSTE"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    // ---- helpers

    private ResultActions assess(UUID transaction, UUID customer, String amount, String correlationId)
            throws Exception {
        var request = post(ASSESS).header(HttpHeaders.AUTHORIZATION, "Bearer SIMULATEUR")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"" + transaction + "\",\"transNum\":\"tn-" + transaction + "\","
                        + "\"customerId\":\"" + customer + "\",\"transDateTime\":\"2020-07-14T02:13:45\","
                        + "\"amount\":" + amount + ",\"category\":\"shopping_net\","
                        + "\"merchLat\":36.011293,\"merchLong\":-82.048315}");
        if (correlationId != null) {
            request = request.header("X-Correlation-Id", correlationId);
        }
        return mvc.perform(request);
    }

    private static UUID stubProfile() {
        UUID customer = UUID.randomUUID();
        downstream.stubFor(WireMock.get(urlEqualTo(profilePath(customer))).willReturn(okJson(
                "{\"customerId\":\"" + customer + "\",\"dob\":\"1978-06-21\",\"gender\":\"M\",\"cityPop\":4154,"
                        + "\"lat\":36.08,\"long\":-81.17,\"state\":\"NC\"}")));
        return customer;
    }

    private static String profilePath(UUID customer) {
        return "/internal/customers/" + customer + "/risk-profile";
    }

    private static String prediction(String set) {
        return "{\"transaction_id\":\"" + UUID.randomUUID() + "\",\"prediction\":0,\"fraud_probability\":0.45,"
                + "\"prediction_set\":" + set + ",\"uncertainty\":0.85,\"uncertainty_level\":\"ELEVEE\","
                + "\"alpha\":0.02,\"model\":{\"name\":\"fraud-detector\",\"version\":\"1\"},\"inference_ms\":2.5}";
    }

    private static Jwt jwt(String role) {
        return Jwt.withTokenValue(role).header("alg", "RS256").subject("user-1")
                .claim("preferred_username", role.toLowerCase()).claim("roles", List.of(role))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(900)).build();
    }
}
