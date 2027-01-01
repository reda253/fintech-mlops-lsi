package ma.fintech.common.overload;

import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Overload limits of D71 (§9.5), as lowest-priority defaults: a service's application.yml, then
 * the env vars named below, still win.
 * <ul>
 *   <li>at most 48 requests at once per pod, the next ones get a {@code 503}
 *       ({@link ConcurrencyLimitFilter}, {@code OVERLOAD_MAX_CONCURRENT});</li>
 *   <li>Tomcat as a safety net behind it: 64 threads (48 + room for probes and refusals), 100
 *       queued tasks and 100 pending connections, never the unbounded default queue;</li>
 *   <li>HikariCP: 4 connections per pod ({@code DB_POOL_SIZE}) so every replica at the HPA maximum
 *       fits under PostgreSQL's {@code max_connections}, and a 2 s wait for a connection
 *       ({@code DB_POOL_TIMEOUT_MS}) instead of 30 s, inside the 2 s decision budget.</li>
 * </ul>
 * Harmless where there is no Tomcat or no DataSource (the reactive gateway): nothing reads them.
 */
public class ResilienceDefaultsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final Map<String, Object> DEFAULTS = Map.of(
            OverloadAutoConfiguration.MAX_CONCURRENT, "${OVERLOAD_MAX_CONCURRENT:48}",
            "server.tomcat.threads.max", "64",
            "server.tomcat.threads.max-queue-capacity", "100",
            "server.tomcat.accept-count", "100",
            "spring.datasource.hikari.maximum-pool-size", "${DB_POOL_SIZE:4}",
            "spring.datasource.hikari.connection-timeout", "${DB_POOL_TIMEOUT_MS:2000}");

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addLast(new MapPropertySource("fintechResilienceDefaults", DEFAULTS));
    }

    /** After the config data processor, so application.yml is already in place and keeps priority. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
