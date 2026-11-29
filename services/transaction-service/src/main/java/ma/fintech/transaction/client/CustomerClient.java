package ma.fintech.transaction.client;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import ma.fintech.transaction.config.TransactionProperties.LookupCache;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Resolves a card number to its customer with {@code POST /internal/customers/lookup} (D33). A card
 * always belongs to the same customer, so results are cached; the cache key is a SHA-256 of the card
 * number, never the number itself (D54). Unknown cards and failures are not cached.
 */
public class CustomerClient implements AutoCloseable {

    /** Response of the lookup (contracts/customer-service.yaml {@code CardLookupResponse}). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CardOwner(UUID customerId, String cardLast4) {
    }

    private final RestClient http;
    private final AutoCloseable pool;
    private final Cache<String, CardOwner> cache;

    public CustomerClient(RestClient http, AutoCloseable pool, LookupCache cacheSettings, MeterRegistry meters) {
        this.http = http;
        this.pool = pool;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(cacheSettings.ttl())
                .maximumSize(cacheSettings.maxSize())
                .recordStats()
                .build();
        CaffeineCacheMetrics.monitor(meters, cache, "customer_lookup");
    }

    /**
     * @throws UnknownCardException         if no customer has this card
     * @throws CustomerUnavailableException if customer-service is down, slow or failing
     */
    public CardOwner lookup(String cardNumber) {
        return cache.get(sha256(cardNumber), key -> call(cardNumber));
    }

    private CardOwner call(String cardNumber) {
        try {
            CardOwner owner = http.post()
                    .uri("/internal/customers/lookup")
                    .body(new LookupRequest(cardNumber))
                    .retrieve()
                    .onStatus(status -> status.isSameCodeAs(HttpStatus.NOT_FOUND), (request, response) -> {
                        throw new UnknownCardException();
                    })
                    .body(CardOwner.class);
            if (owner == null || owner.customerId() == null) {
                throw new CustomerUnavailableException(new IllegalStateException("empty lookup response"));
            }
            return owner;
        } catch (RestClientException e) {
            throw new CustomerUnavailableException(e);
        }
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    @Override
    public void close() throws Exception {
        pool.close();
    }

    record LookupRequest(String cardNumber) {
        @Override
        public String toString() {
            return "LookupRequest[cardNumber=****]";
        }
    }
}
