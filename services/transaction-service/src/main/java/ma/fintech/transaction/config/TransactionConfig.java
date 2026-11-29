package ma.fintech.transaction.config;

import ma.fintech.common.security.AuthorizationRules;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(TransactionProperties.class)
public class TransactionConfig {

    /** Role matrix (contracts/gateway-routes.md): create = SIMULATEUR; read = ADMIN, ANALYSTE. */
    @Bean
    AuthorizationRules transactionRules() {
        return rules -> rules
                .requestMatchers(HttpMethod.POST, "/api/v1/transactions").hasRole("SIMULATEUR")
                .requestMatchers(HttpMethod.GET, "/api/v1/transactions", "/api/v1/transactions/**")
                .hasAnyRole("ADMIN", "ANALYSTE")
                .requestMatchers("/api/v1/transactions", "/api/v1/transactions/**").denyAll();
    }
}
