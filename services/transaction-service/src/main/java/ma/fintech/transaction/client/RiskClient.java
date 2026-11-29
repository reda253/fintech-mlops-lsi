package ma.fintech.transaction.client;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import ma.fintech.transaction.domain.DecisionReason;
import ma.fintech.transaction.domain.RiskAssessment;
import ma.fintech.transaction.domain.RiskDecision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

/**
 * {@code POST /internal/risk/assess} (contracts/risk-service.yaml): 2 s timeout, circuit breaker,
 * no retry (§3.6). risk-service is idempotent on {@code transactionId}, so the re-evaluation job can
 * call it again for the same transaction safely.
 *
 * <p>Any failure (down, timeout, 5xx, circuit open) gives an empty result: the caller keeps the
 * transaction {@code EN_ATTENTE}. Nothing here can turn a failure into an approval.
 */
public class RiskClient implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(RiskClient.class);

    private final RestClient http;
    private final AutoCloseable pool;
    private final CircuitBreaker breaker;

    public RiskClient(RestClient http, AutoCloseable pool, CircuitBreaker breaker) {
        this.http = http;
        this.pool = pool;
        this.breaker = breaker;
    }

    public Optional<RiskAssessment> assess(AssessRequest request) {
        try {
            Assessment assessment = breaker.executeSupplier(() -> http.post()
                    .uri("/internal/risk/assess")
                    .body(request)
                    .retrieve()
                    .body(Assessment.class));
            if (assessment == null || assessment.decision() == null || assessment.reason() == null) {
                log.warn("risk-service returned an incomplete assessment for transaction {}", request.transactionId());
                return Optional.empty();
            }
            return Optional.of(assessment.toDomain());
        } catch (CallNotPermittedException e) {
            log.debug("Risk circuit open, transaction {} stays EN_ATTENTE", request.transactionId());
            return Optional.empty();
        } catch (RuntimeException e) {
            log.warn("risk-service unavailable for transaction {}: {}", request.transactionId(), e.toString());
            return Optional.empty();
        }
    }

    /** {@code false} while the circuit is open: the job then stops its batch instead of failing each row. */
    public boolean acceptingCalls() {
        CircuitBreaker.State state = breaker.getState();
        return state != CircuitBreaker.State.OPEN && state != CircuitBreaker.State.FORCED_OPEN;
    }

    @Override
    public void close() throws Exception {
        pool.close();
    }

    /** contracts/risk-service.yaml {@code AssessRequest}: raw fields only, features are the model's job (D13). */
    public record AssessRequest(UUID transactionId, String transNum, UUID customerId, String transDateTime,
                                BigDecimal amount, String category, double merchLat, double merchLong) {
    }

    /** contracts/risk-service.yaml {@code Assessment}; fields the transaction does not keep are ignored. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Assessment(UUID id, UUID transactionId, RiskDecision decision, DecisionReason reason,
                      Double fraudProbability, List<Integer> predictionSet, Double uncertainty, String modelName,
                      String modelVersion, UUID reviewId, Instant assessedAt) {

        RiskAssessment toDomain() {
            return new RiskAssessment(decision, reason, fraudProbability, predictionSet, uncertainty,
                    qualifiedVersion(modelName, modelVersion), reviewId);
        }
    }

    /** risk returns name and version apart; transactions and events carry {@code fraud-detector:8} (D57). */
    static String qualifiedVersion(String name, String version) {
        if (version == null) {
            return null;
        }
        if (name == null || name.isBlank() || version.contains(":")) {
            return version;
        }
        return name + ":" + version;
    }
}
