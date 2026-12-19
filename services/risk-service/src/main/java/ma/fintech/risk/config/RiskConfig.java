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
    private static final String REVIEWS = "/api/v1/risk/reviews";
    private static final String REVIEW = "/api/v1/risk/reviews/*";
    private static final String REVIEW_DECISION = "/api/v1/risk/reviews/*/decision";
    private static final String FEEDBACK = "/api/v1/risk/feedback";

    /**
     * Role matrix (contracts/gateway-routes.md): assessments = ADMIN, ANALYSTE; reviews read and decide =
     * ANALYSTE; feedback = SIMULATEUR. {@code /internal/**} accepts any valid token and is restricted by NetworkPolicy (D33, D34).
     */
    @Bean
    AuthorizationRules riskRules() {
        return rules -> rules
                .requestMatchers(HttpMethod.GET, ASSESSMENTS).hasAnyRole("ADMIN", "ANALYSTE")
                .requestMatchers(ASSESSMENTS).denyAll()
                .requestMatchers(HttpMethod.GET, REVIEWS, REVIEW).hasRole("ANALYSTE")
                .requestMatchers(HttpMethod.POST, REVIEW_DECISION).hasRole("ANALYSTE")
                .requestMatchers(REVIEWS + "/**").denyAll()
                .requestMatchers(HttpMethod.POST, FEEDBACK).hasRole("SIMULATEUR")
                .requestMatchers(FEEDBACK + "/**").denyAll();
    }
}
