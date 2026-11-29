package ma.fintech.transaction.client;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import ma.fintech.transaction.config.TransactionProperties.ServiceAccount;
import org.springframework.web.client.RestClient;

/**
 * JWT of transaction-service's own account, for calls made outside any request (the re-evaluation
 * job, D55). {@code /internal/**} needs a valid JWT and the job has no caller token to forward. The
 * token is reused until one minute before it expires.
 */
public class ServiceTokenProvider {

    /** Renew this long before {@code exp}, so a token never expires between here and risk-service. */
    static final Duration MARGIN = Duration.ofMinutes(1);

    private final RestClient auth;
    private final ServiceAccount account;
    private final Clock clock;

    private String token;
    private Instant renewAt = Instant.MIN;

    public ServiceTokenProvider(RestClient auth, ServiceAccount account, Clock clock) {
        this.auth = auth;
        this.account = account;
        this.clock = clock;
    }

    /**
     * @throws IllegalStateException if the service account is not configured
     */
    public synchronized String token() {
        if (token == null || !clock.instant().isBefore(renewAt)) {
            if (account == null || !account.configured()) {
                throw new IllegalStateException("No service account (TX_SERVICE_USERNAME / TX_SERVICE_PASSWORD):"
                        + " cannot call risk-service outside a request");
            }
            TokenResponse response = auth.post()
                    .uri("/api/v1/auth/login")
                    .body(new LoginRequest(account.username(), account.password()))
                    .retrieve()
                    .body(TokenResponse.class);
            if (response == null || response.accessToken() == null) {
                throw new IllegalStateException("auth-service returned no access token");
            }
            token = response.accessToken();
            renewAt = clock.instant().plusSeconds(response.expiresIn()).minus(MARGIN);
        }
        return token;
    }

    record LoginRequest(String username, String password) {
        @Override
        public String toString() {
            return "LoginRequest[username=" + username + ", password=****]";
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record TokenResponse(String accessToken, long expiresIn) {
        @Override
        public String toString() {
            return "TokenResponse[expiresIn=" + expiresIn + "]";
        }
    }
}
