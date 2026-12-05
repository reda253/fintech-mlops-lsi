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

    private static final String TRANSACTIONS = "/api/v1/transactions";
    private static final String TRANSACTIONS_ALL = TRANSACTIONS + "/**";

    /** Role matrix (contracts/gateway-routes.md): create = SIMULATEUR; read = ADMIN, ANALYSTE. */
    @Bean
    AuthorizationRules transactionRules() {
        return rules -> rules
                .requestMatchers(HttpMethod.POST, TRANSACTIONS).hasRole("SIMULATEUR")
                .requestMatchers(HttpMethod.GET, TRANSACTIONS, TRANSACTIONS_ALL).hasAnyRole("ADMIN", "ANALYSTE")
                .requestMatchers(TRANSACTIONS, TRANSACTIONS_ALL).denyAll();
    }
}
