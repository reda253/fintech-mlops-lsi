package ma.fintech.risk.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code risk.*} in application.yml. Every value comes from an env var or a dev default (§3.6). */
@ConfigurationProperties("risk")
public record RiskProperties(Clients clients, Breaker circuitBreaker, ProfileCache profileCache, Feedback feedback) {

    public record Clients(Client customer, Client ml, Duration connectionTimeToLive) {
    }

    /** @param retries extra attempts after the first one, for failures safe to repeat */
    public record Client(String baseUrl, Duration connectTimeout, Duration readTimeout, int retries) {
    }

    public record Breaker(int slidingWindowSize, int minimumNumberOfCalls, float failureRateThreshold,
                          Duration openDuration) {
    }

    public record ProfileCache(Duration ttl, long maxSize) {
    }

    /** Label matching job (§5.9). */
    public record Feedback(long intervalMs, int batchSize) {
    }
}
