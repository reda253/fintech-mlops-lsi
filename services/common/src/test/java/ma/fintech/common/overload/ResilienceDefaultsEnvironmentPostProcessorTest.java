package ma.fintech.common.overload;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class ResilienceDefaultsEnvironmentPostProcessorTest {

    private final ResilienceDefaultsEnvironmentPostProcessor processor = new ResilienceDefaultsEnvironmentPostProcessor();

    @Test
    void appliesTheOverloadLimitsOfD71() {
        StandardEnvironment environment = new StandardEnvironment();

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("fintech.overload.max-concurrent-requests", Integer.class)).isEqualTo(48);
        assertThat(environment.getProperty("server.tomcat.threads.max")).isEqualTo("64");
        assertThat(environment.getProperty("server.tomcat.threads.max-queue-capacity")).isEqualTo("100");
        assertThat(environment.getProperty("spring.datasource.hikari.maximum-pool-size", Integer.class)).isEqualTo(4);
        assertThat(environment.getProperty("spring.datasource.hikari.connection-timeout", Long.class)).isEqualTo(2000L);
    }

    @Test
    void envVarsOverrideTheDefaults() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("env",
                Map.of("DB_POOL_SIZE", "7", "OVERLOAD_MAX_CONCURRENT", "20")));

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("spring.datasource.hikari.maximum-pool-size", Integer.class)).isEqualTo(7);
        assertThat(environment.getProperty("fintech.overload.max-concurrent-requests", Integer.class)).isEqualTo(20);
    }

    @Test
    void aServiceSettingStillWins() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("application",
                Map.of("spring.datasource.hikari.maximum-pool-size", "6")));

        processor.postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("spring.datasource.hikari.maximum-pool-size", Integer.class)).isEqualTo(6);
    }
}
