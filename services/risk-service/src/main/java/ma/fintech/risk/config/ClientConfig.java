package ma.fintech.risk.config;

import java.time.Clock;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import ma.fintech.common.http.CallerTokenInterceptor;
import ma.fintech.common.http.PooledHttp;
import ma.fintech.risk.client.CustomerProfileClient;
import ma.fintech.risk.client.MlClient;
import ma.fintech.risk.config.RiskProperties.Breaker;
import ma.fintech.risk.config.RiskProperties.Client;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Clients of customer-service and ml-service. Each starts from the injected {@code RestClient.Builder},
 * so common's {@code X-Correlation-Id} interceptor applies (D38), and gets its own pool, timeouts and
 * circuit breaker (§3.6).
 */
@Configuration(proxyBeanMethods = false)
public class ClientConfig {

    /** Breaker names in Prometheus; the Grafana panels and alerts match {@code .*ml.*} (D60). */
    public static final String ML_BREAKER = "ml-service";
    public static final String CUSTOMER_BREAKER = "customer-service";

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    CircuitBreaker mlCircuitBreaker(RiskProperties properties, MeterRegistry meters) {
        return breaker(ML_BREAKER, properties.circuitBreaker(), meters);
    }

    @Bean
    CircuitBreaker customerCircuitBreaker(RiskProperties properties, MeterRegistry meters) {
        return breaker(CUSTOMER_BREAKER, properties.circuitBreaker(), meters);
    }

    @Bean
    CustomerProfileClient customerProfileClient(RestClient.Builder builder, RiskProperties properties,
                                                CircuitBreaker customerCircuitBreaker, MeterRegistry meters) {
        Client settings = properties.clients().customer();
        HttpComponentsClientHttpRequestFactory pool = pool(settings, properties);
        RestClient http = builder.clone().baseUrl(settings.baseUrl()).requestFactory(pool)
                .requestInterceptor(new CallerTokenInterceptor()).build();
        return new CustomerProfileClient(http, pool::destroy, customerCircuitBreaker, settings.retries(),
                properties.profileCache(), meters);
    }

    /** {@code /predict} has no auth (network-restricted, never routed): no token is sent. */
    @Bean
    MlClient mlClient(RestClient.Builder builder, RiskProperties properties, CircuitBreaker mlCircuitBreaker) {
        Client settings = properties.clients().ml();
        HttpComponentsClientHttpRequestFactory pool = pool(settings, properties);
        RestClient http = builder.clone().baseUrl(settings.baseUrl()).requestFactory(pool).build();
        return new MlClient(http, pool::destroy, mlCircuitBreaker, settings.retries());
    }

    /**
     * 50 % failures over the last 20 calls opens the breaker for 30 s; its state is exported to
     * Prometheus. Not a registry bean, so it never clashes with the Resilience4j auto-configuration.
     */
    private static CircuitBreaker breaker(String name, Breaker settings, MeterRegistry meters) {
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(settings.slidingWindowSize())
                .minimumNumberOfCalls(settings.minimumNumberOfCalls())
                .failureRateThreshold(settings.failureRateThreshold())
                .waitDurationInOpenState(settings.openDuration())
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build());
        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(meters);
        return registry.circuitBreaker(name);
    }

    private static HttpComponentsClientHttpRequestFactory pool(Client settings, RiskProperties properties) {
        return PooledHttp.factory(settings.connectTimeout(), settings.readTimeout(),
                properties.clients().connectionTimeToLive());
    }
}
