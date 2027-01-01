package ma.fintech.common.overload;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

/**
 * Registers {@link ConcurrencyLimitFilter} right after {@code CorrelationIdFilter}, so a refusal
 * still carries {@code X-Correlation-Id}, and before Spring Security, so a refusal costs no JWT
 * check. The limit comes from {@code fintech.overload.max-concurrent-requests}, whose default is set
 * by {@link ResilienceDefaultsEnvironmentPostProcessor}.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBooleanProperty(name = "fintech.overload.enabled", matchIfMissing = true)
public class OverloadAutoConfiguration {

    static final String MAX_CONCURRENT = "fintech.overload.max-concurrent-requests";

    @Bean
    ConcurrencyLimitFilter concurrencyLimitFilter(Environment environment) {
        return new ConcurrencyLimitFilter(environment.getRequiredProperty(MAX_CONCURRENT, Integer.class));
    }

    @Bean
    FilterRegistrationBean<ConcurrencyLimitFilter> concurrencyLimitFilterRegistration(ConcurrencyLimitFilter filter) {
        FilterRegistrationBean<ConcurrencyLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }

    /** Separate so the filter does not need Micrometer on the classpath. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.micrometer.core.instrument.MeterRegistry")
    static class Metrics {

        @Bean
        InitializingBean concurrencyLimitMetrics(ConcurrencyLimitFilter filter, ObjectProvider<MeterRegistry> registry) {
            return () -> registry.ifAvailable(meters -> filter.onRejected(
                    Counter.builder("http.server.requests.rejected")
                            .description("Requests refused with 503 because the pod was at its concurrency limit")
                            .tag("reason", "overload")
                            .register(meters)::increment));
        }
    }
}
