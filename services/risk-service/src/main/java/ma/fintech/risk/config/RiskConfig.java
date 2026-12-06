package ma.fintech.risk.config;

import ma.fintech.common.security.AuthorizationRules;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RiskProperties.class)
public class RiskConfig {

    private static final String ASSESSMENTS = "/api/v1/risk/assessments/**";

    /**
     * Role matrix (contracts/gateway-routes.md): assessments = ADMIN, ANALYSTE. {@code /internal/**}
     * accepts any valid token and is restricted by NetworkPolicy (D33, D34).
     */
    @Bean
    AuthorizationRules riskRules() {
        return rules -> rules
                .requestMatchers(HttpMethod.GET, ASSESSMENTS).hasAnyRole("ADMIN", "ANALYSTE")
                .requestMatchers(ASSESSMENTS).denyAll();
    }
}
