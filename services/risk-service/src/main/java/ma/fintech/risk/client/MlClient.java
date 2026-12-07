package ma.fintech.risk.client;

import java.net.ConnectException;
import java.util.Optional;
import java.util.Set;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import ma.fintech.risk.domain.DecisionPolicy;
import ma.fintech.risk.domain.Prediction;
import ma.fintech.risk.domain.UncertaintyLevel;
import org.apache.hc.core5.http.NoHttpResponseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Calls ml-service {@code /predict}: 800 ms, 1 retry on connection errors only, circuit breaker
 * (§3.6, D60). Never throws: any failure (down, slow, 4xx/5xx, open circuit, unreadable answer) is an
 * empty result, and the caller falls back to REVUE {@code ML_INDISPONIBLE}. Unreadable answers count as
 * failures for the breaker.
 */
public class MlClient implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(MlClient.class);
    private static final Set<String> LEVELS = Set.of("FAIBLE", "ELEVEE");
    /** Width of assessments.model_name / model_version. */
    private static final int MAX_NAME = 64;
    private static final int MAX_VERSION = 32;

    private final RestClient http;
    private final AutoCloseable pool;
    private final CircuitBreaker breaker;
    private final int retries;

    public MlClient(RestClient http, AutoCloseable pool, CircuitBreaker breaker, int retries) {
        this.http = http;
        this.pool = pool;
        this.breaker = breaker;
        this.retries = retries;
    }

    public Optional<Prediction> predict(PredictRequest request) {
        try {
            return Optional.of(breaker.executeSupplier(
                    () -> Retries.withRetries(retries, MlClient::connectionError, () -> call(request))));
        } catch (CallNotPermittedException e) {
            log.warn("ml-service circuit open, transaction {} goes to review", request.transactionId());
            return Optional.empty();
        } catch (RuntimeException e) {
            log.warn("ml-service failed for transaction {}: {}", request.transactionId(), e.toString());
            return Optional.empty();
        }
    }

    private Prediction call(PredictRequest request) {
        long start = System.nanoTime();
        PredictResponse response = http.post()
                .uri("/predict")
                .body(request)
                .retrieve()
                .body(PredictResponse.class);
        double latencyMs = (System.nanoTime() - start) / 1_000_000.0;
        return toPrediction(response, latencyMs);
    }

    static Prediction toPrediction(PredictResponse response, double latencyMs) {
        if (!usable(response)) {
            throw new MalformedPredictionException();
        }
        return new Prediction(response.fraudProbability(), response.predictionSet(), response.uncertainty(),
                UncertaintyLevel.valueOf(response.uncertaintyLevel()), response.alpha(), response.model().name(),
                response.model().version(), latencyMs);
    }

    /**
     * Only a request that never reached ml-service is repeated: a read timeout already used the 800 ms
     * budget, and an error answer would come back the same.
     */
    static boolean connectionError(RuntimeException e) {
        return e instanceof ResourceAccessException
                && (e.getCause() instanceof ConnectException || e.getCause() instanceof NoHttpResponseException);
    }

    private static boolean usable(PredictResponse response) {
        return response != null
                && DecisionPolicy.isValid(response.predictionSet())
                && scores(response)
                && model(response.model());
    }

    private static boolean scores(PredictResponse response) {
        return probability(response.fraudProbability())
                && probability(response.uncertainty())
                && LEVELS.contains(response.uncertaintyLevel());
    }

    private static boolean model(PredictResponse.Model model) {
        return model != null && text(model.name(), MAX_NAME) && text(model.version(), MAX_VERSION);
    }

    private static boolean probability(Double value) {
        return value != null && value >= 0.0 && value <= 1.0;
    }

    private static boolean text(String value, int maxLength) {
        return value != null && !value.isBlank() && value.length() <= maxLength;
    }

    @Override
    public void close() throws Exception {
        pool.close();
    }

    /** ml-service answered 200 with something the policy cannot use. */
    static final class MalformedPredictionException extends RuntimeException {
        MalformedPredictionException() {
            super("malformed /predict response");
        }
    }
}
