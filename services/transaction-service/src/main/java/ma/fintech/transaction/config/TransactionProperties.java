package ma.fintech.transaction.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code transaction.*} in application.yml. Every value comes from an env var with a dev default. */
@ConfigurationProperties("transaction")
public record TransactionProperties(Clients clients, ServiceAccount serviceAccount, Breaker riskCircuitBreaker,
                                    Reevaluation reevaluation, LookupCache lookupCache) {

    public record Clients(Client customer, Client risk, Client auth, Duration connectionTimeToLive) {
    }

    public record Client(String baseUrl, Duration connectTimeout, Duration readTimeout) {
    }

    /** Account the re-evaluation job logs in with, since it has no caller token to forward (D55). */
    public record ServiceAccount(String username, String password) {

        public boolean configured() {
            return username != null && !username.isBlank() && password != null && !password.isBlank();
        }

        @Override
        public String toString() {
            return "ServiceAccount[username=" + username + ", password=****]";
        }
    }

    public record Breaker(int slidingWindowSize, int minimumNumberOfCalls, float failureRateThreshold,
                          Duration openDuration) {
    }

    /** The tick itself is {@code transaction.reevaluation.interval-ms}, read by {@code @Scheduled}. */
    public record Reevaluation(Duration minAge, int batchSize) {
    }

    public record LookupCache(Duration ttl, long maxSize) {
    }
}
