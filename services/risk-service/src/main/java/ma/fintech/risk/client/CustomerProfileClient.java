package ma.fintech.risk.client;

import java.util.Optional;
import java.util.UUID;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import ma.fintech.risk.config.RiskProperties.ProfileCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Reads the customer fields the model needs (D34), 500 ms, 1 retry (§3.6). Profiles are cached
 * 10 min, so a customer-service outage only hurts customers not seen recently: for them the caller
 * falls back to REVUE {@code CLIENT_INDISPONIBLE} (D59). Never throws.
 */
public class CustomerProfileClient implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(CustomerProfileClient.class);

    private final RestClient http;
    private final AutoCloseable pool;
    private final CircuitBreaker breaker;
    private final int retries;
    private final Cache<UUID, RiskProfile> cache;

    public CustomerProfileClient(RestClient http, AutoCloseable pool, CircuitBreaker breaker, int retries,
                                 ProfileCache cacheSettings, MeterRegistry meters) {
        this.http = http;
        this.pool = pool;
        this.breaker = breaker;
        this.retries = retries;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(cacheSettings.ttl())
                .maximumSize(cacheSettings.maxSize())
                .recordStats()
                .build();
        CaffeineCacheMetrics.monitor(meters, cache, "customer_risk_profile");
    }

    /** The profile, or empty if the customer is unknown or customer-service cannot answer. */
    public Optional<RiskProfile> profile(UUID customerId) {
        RiskProfile cached = cache.getIfPresent(customerId);
        if (cached != null) {
            return Optional.of(cached);
        }
        try {
            Optional<RiskProfile> profile = breaker.executeSupplier(
                    () -> Retries.withRetries(retries, CustomerProfileClient::retryable, () -> call(customerId)));
            profile.ifPresent(p -> cache.put(customerId, p));
            return profile;
        } catch (RuntimeException e) {
            log.warn("Risk profile of customer {} unavailable: {}", customerId, e.toString());
            return Optional.empty();
        }
    }

    private Optional<RiskProfile> call(UUID customerId) {
        try {
            RiskProfile profile = http.get()
                    .uri("/internal/customers/{id}/risk-profile", customerId)
                    .retrieve()
                    .body(RiskProfile.class);
            if (profile == null || profile.dob() == null || profile.gender() == null || profile.state() == null) {
                throw new IllegalStateException("incomplete risk profile");
            }
            return Optional.of(profile);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                // A clean answer, not an outage: does not count against the breaker.
                log.warn("Customer {} not found by customer-service", customerId);
                return Optional.empty();
            }
            throw e;
        }
    }

    /** A GET is safe to repeat, except when the server said the request itself is wrong. */
    private static boolean retryable(RuntimeException e) {
        return e instanceof RestClientException
                && !(e instanceof RestClientResponseException r && r.getStatusCode().is4xxClientError());
    }

    @Override
    public void close() throws Exception {
        pool.close();
    }
}
