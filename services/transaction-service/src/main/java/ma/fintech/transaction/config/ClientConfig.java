package ma.fintech.transaction.config;

import java.time.Clock;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import ma.fintech.common.http.PooledHttp;
import ma.fintech.transaction.client.BearerTokenInterceptor;
import ma.fintech.transaction.client.CustomerClient;
import ma.fintech.transaction.client.RiskClient;
import ma.fintech.transaction.client.ServiceTokenProvider;
import ma.fintech.transaction.config.TransactionProperties.Breaker;
import ma.fintech.transaction.config.TransactionProperties.Client;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Clients of customer-service, risk-service and auth-service. Each one starts from the injected
 * {@code RestClient.Builder}, so common's {@code X-Correlation-Id} interceptor applies (D38), and gets
 * its own pool and timeouts (§3.6).
 */
@Configuration(proxyBeanMethods = false)
public class ClientConfig {

    /** Name of the breaker in Prometheus ({@code resilience4j_circuitbreaker_state{name="risk"}}). */
    public static final String RISK_BREAKER = "risk";

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ServiceTokenProvider serviceTokenProvider(RestClient.Builder builder, TransactionProperties properties, Clock clock) {
        // Login call: no bearer interceptor (it is the one that gets the token).
        RestClient auth = client(builder, properties.clients().auth(), properties);
        return new ServiceTokenProvider(auth, properties.serviceAccount(), clock);
    }

    @Bean
    BearerTokenInterceptor bearerTokenInterceptor(ServiceTokenProvider serviceTokens) {
        return new BearerTokenInterceptor(serviceTokens);
    }

    @Bean
    CustomerClient customerClient(RestClient.Builder builder, TransactionProperties properties,
                                  BearerTokenInterceptor bearer, MeterRegistry meters) {
        Client settings = properties.clients().customer();
        HttpComponentsClientHttpRequestFactory pool = pool(settings, properties);
        RestClient http = builder.clone().baseUrl(settings.baseUrl()).requestFactory(pool)
                .requestInterceptor(bearer).build();
        return new CustomerClient(http, pool::destroy, properties.lookupCache(), meters);
    }

    @Bean
    RiskClient riskClient(RestClient.Builder builder, TransactionProperties properties,
                          BearerTokenInterceptor bearer, CircuitBreaker riskCircuitBreaker) {
        Client settings = properties.clients().risk();
        HttpComponentsClientHttpRequestFactory pool = pool(settings, properties);
        RestClient http = builder.clone().baseUrl(settings.baseUrl()).requestFactory(pool)
                .requestInterceptor(bearer).build();
        return new RiskClient(http, pool::destroy, riskCircuitBreaker);
    }

    /** 50 % failures over the last 20 calls opens it for 30 s; its state is exported to Prometheus (§3.6). */
    @Bean
    CircuitBreaker riskCircuitBreaker(TransactionProperties properties, MeterRegistry meters) {
        Breaker settings = properties.riskCircuitBreaker();
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(settings.slidingWindowSize())
                .minimumNumberOfCalls(settings.minimumNumberOfCalls())
                .failureRateThreshold(settings.failureRateThreshold())
                .waitDurationInOpenState(settings.openDuration())
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build());
        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(meters);
        return registry.circuitBreaker(RISK_BREAKER);
    }

    private static RestClient client(RestClient.Builder builder, Client settings, TransactionProperties properties) {
        return builder.clone().baseUrl(settings.baseUrl()).requestFactory(pool(settings, properties)).build();
    }

    private static HttpComponentsClientHttpRequestFactory pool(Client settings, TransactionProperties properties) {
        return PooledHttp.factory(settings.connectTimeout(), settings.readTimeout(),
                properties.clients().connectionTimeToLive());
    }
}
