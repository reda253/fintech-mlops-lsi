package ma.fintech.audit.config;

import ma.fintech.common.security.AuthorizationRules;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Role matrix (contracts/gateway-routes.md): the audit log is for ADMIN only. */
@Configuration(proxyBeanMethods = false)
class AuditConfig {

    @Bean
    AuthorizationRules auditRules() {
        return rules -> rules.requestMatchers("/api/v1/audit/**").hasRole("ADMIN");
    }
}
