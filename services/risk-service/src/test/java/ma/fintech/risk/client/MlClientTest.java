package ma.fintech.risk.client;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import ma.fintech.common.http.PooledHttp;
import ma.fintech.risk.domain.Assessment.Subject;
import ma.fintech.risk.domain.Prediction;
import ma.fintech.risk.domain.UncertaintyLevel;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

/** {@code /predict} stubbed with WireMock, through the real pool (timeouts) and a small breaker. */
class MlClientTest {

    private static final String PREDICT = "/predict";
    static final WireMockServer ml = new WireMockServer(options().dynamicPort());

    private HttpComponentsClientHttpRequestFactory factory;
    private CircuitBreaker breaker;
    private MlClient client;

    @BeforeAll
    static void start() {
        ml.start();
    }

    @AfterAll
    static void stop() {
        ml.stop();
    }

    @BeforeEach
    void setUp() {
        ml.resetAll();
        factory = PooledHttp.factory(Duration.ofMillis(200), Duration.ofMillis(800), Duration.ofSeconds(30));
        breaker = CircuitBreaker.of("ml-service", CircuitBreakerConfig.custom()
                .slidingWindowSize(4).minimumNumberOfCalls(4).failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMinutes(1)).build());
        client = new MlClient(RestClient.builder().baseUrl(ml.baseUrl()).requestFactory(factory).build(),
                factory::destroy, breaker, 1);
    }

    @AfterEach
    void tearDown() throws Exception {
        client.close();
    }

    @Test
    void sendsRawSnakeCaseFieldsAndMapsTheAnswer() {
        ml.stubFor(post(urlEqualTo(PREDICT)).willReturn(okJson(answer("[1]", "0.92", "\"8\""))));

        Optional<Prediction> prediction = client.predict(request());

        assertThat(prediction).hasValueSatisfying(p -> {
            assertThat(p.predictionSet()).containsExactly(1);
            assertThat(p.fraudProbability()).isEqualTo(0.92);
            assertThat(p.uncertainty()).isEqualTo(0.15);
            assertThat(p.uncertaintyLevel()).isEqualTo(UncertaintyLevel.FAIBLE);
            assertThat(p.alpha()).isEqualTo(0.02);
            assertThat(p.modelName()).isEqualTo("fraud-detector");
            assertThat(p.modelVersion()).isEqualTo("8");
            assertThat(p.latencyMs()).isPositive();
        });
        ml.verify(postRequestedFor(urlEqualTo(PREDICT))
                .withRequestBody(matchingJsonPath("$.transaction_id"))
                .withRequestBody(matchingJsonPath("$.trans_datetime", equalTo("2020-07-14T02:13:45")))
                .withRequestBody(matchingJsonPath("$.amount", equalTo("900.5")))
                .withRequestBody(matchingJsonPath("$.category", equalTo("shopping_net")))
                .withRequestBody(matchingJsonPath("$.merch_lat"))
                .withRequestBody(matchingJsonPath("$.merch_long"))
                .withRequestBody(matchingJsonPath("$.customer.dob", equalTo("1988-03-09")))
                .withRequestBody(matchingJsonPath("$.customer.gender", equalTo("F")))
                .withRequestBody(matchingJsonPath("$.customer.city_pop", equalTo("1234")))
                .withRequestBody(matchingJsonPath("$.customer.long"))
                .withRequestBody(matchingJsonPath("$.customer.state", equalTo("NC"))));
    }

    @Test
    void emptySetIsAValidAnswer() {
        ml.stubFor(post(urlEqualTo(PREDICT)).willReturn(okJson(answer("[]", "0.5", "\"1\""))));

        assertThat(client.predict(request())).hasValueSatisfying(p -> assertThat(p.predictionSet()).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(ints = {422, 500, 503})
    void errorAnswersAreNotRetried(int status) {
        ml.stubFor(post(urlEqualTo(PREDICT)).willReturn(aResponse().withStatus(status)));

        assertThat(client.predict(request())).isEmpty();
        ml.verify(1, postRequestedFor(urlEqualTo(PREDICT)));
    }

    @Test
    void readTimeoutIsNotRetried() {
        ml.stubFor(post(urlEqualTo(PREDICT))
                .willReturn(okJson(answer("[0]", "0.03", "\"1\"")).withFixedDelay(1_500)));

        assertThat(client.predict(request())).isEmpty();
        ml.verify(1, postRequestedFor(urlEqualTo(PREDICT)));
    }

    @Test
    void connectionErrorIsRetriedOnce() {
        ml.stubFor(post(urlEqualTo(PREDICT)).inScenario("flaky").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)).willSetStateTo("up"));
        ml.stubFor(post(urlEqualTo(PREDICT)).inScenario("flaky").whenScenarioStateIs("up")
                .willReturn(okJson(answer("[0]", "0.03", "\"1\""))));

        assertThat(client.predict(request())).isPresent();
        ml.verify(2, postRequestedFor(urlEqualTo(PREDICT)));
    }

    @Test
    void persistentConnectionErrorGivesUpAfterOneRetry() {
        ml.stubFor(post(urlEqualTo(PREDICT)).willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));

        assertThat(client.predict(request())).isEmpty();
        ml.verify(2, postRequestedFor(urlEqualTo(PREDICT)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"prediction_set\":[2],\"fraud_probability\":0.5,\"uncertainty\":0.1,\"uncertainty_level\":\"FAIBLE\",\"model\":{\"name\":\"m\",\"version\":\"1\"}}",
            "{\"prediction_set\":[0,0],\"fraud_probability\":0.5,\"uncertainty\":0.1,\"uncertainty_level\":\"FAIBLE\",\"model\":{\"name\":\"m\",\"version\":\"1\"}}",
            "{\"prediction_set\":[0],\"fraud_probability\":1.5,\"uncertainty\":0.1,\"uncertainty_level\":\"FAIBLE\",\"model\":{\"name\":\"m\",\"version\":\"1\"}}",
            "{\"prediction_set\":[0],\"fraud_probability\":0.5,\"uncertainty\":-1,\"uncertainty_level\":\"FAIBLE\",\"model\":{\"name\":\"m\",\"version\":\"1\"}}",
            "{\"prediction_set\":[0],\"fraud_probability\":0.5,\"uncertainty\":0.1,\"uncertainty_level\":\"HAUTE\",\"model\":{\"name\":\"m\",\"version\":\"1\"}}",
            "{\"prediction_set\":[0],\"fraud_probability\":0.5,\"uncertainty\":0.1,\"uncertainty_level\":\"FAIBLE\"}",
            "{\"prediction_set\":[0],\"fraud_probability\":0.5,\"uncertainty\":0.1,\"uncertainty_level\":\"FAIBLE\",\"model\":{\"name\":\" \",\"version\":\"1\"}}",
            "{\"prediction_set\":[0],\"fraud_probability\":0.5,\"uncertainty\":0.1,\"uncertainty_level\":\"FAIBLE\",\"model\":{\"name\":\"m\",\"version\":\"123456789012345678901234567890123\"}}",
            "not json"})
    void unreadableAnswerIsAFailure(String body) {
        ml.stubFor(post(urlEqualTo(PREDICT)).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody(body)));

        assertThat(client.predict(request())).isEmpty();
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isEqualTo(1);
    }

    @Test
    void openCircuitStopsCallingTheModel() {
        ml.stubFor(post(urlEqualTo(PREDICT)).willReturn(aResponse().withStatus(503)));
        for (int i = 0; i < 4; i++) {
            assertThat(client.predict(request())).isEmpty();
        }
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);

        assertThat(client.predict(request())).isEmpty();
        ml.verify(4, postRequestedFor(urlEqualTo(PREDICT)));
    }

    @Test
    void onlyConnectionFailuresAreRetryable() {
        assertThat(MlClient.connectionError(new ResourceAccessException("x", new ConnectException()))).isTrue();
        assertThat(MlClient.connectionError(new ResourceAccessException("x", new SocketTimeoutException())))
                .isFalse();
        assertThat(MlClient.connectionError(new IllegalStateException())).isFalse();
    }

    static PredictRequest request() {
        Subject subject = new Subject(UUID.randomUUID(), "t-1", UUID.randomUUID(),
                LocalDateTime.parse("2020-07-14T02:13:45"), new BigDecimal("900.50"), "shopping_net", 36.07, -81.18);
        RiskProfile profile = new RiskProfile(subject.customerId(), "1988-03-09", "F", 1234, 36.08, -81.17, "NC");
        return PredictRequest.of(subject, profile);
    }

    static String answer(String set, String probability, String version) {
        return "{\"transaction_id\":\"" + UUID.randomUUID() + "\",\"prediction\":1,\"fraud_probability\":"
                + probability + ",\"prediction_set\":" + set + ",\"uncertainty\":0.15,\"uncertainty_level\":"
                + "\"FAIBLE\",\"alpha\":0.02,\"model\":{\"name\":\"fraud-detector\",\"version\":" + version
                + "},\"inference_ms\":3.2}";
    }
}
