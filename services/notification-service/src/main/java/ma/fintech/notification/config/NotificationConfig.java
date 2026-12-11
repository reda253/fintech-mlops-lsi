package ma.fintech.notification.config;

import java.time.Clock;

import ma.fintech.common.security.AuthorizationRules;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Role matrix (contracts/gateway-routes.md) and the SSE heartbeat scheduler. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class NotificationConfig {

    /** Notifications: ADMIN and ANALYSTE, never SIMULATEUR. */
    @Bean
    AuthorizationRules notificationRules() {
        return rules -> rules.requestMatchers("/api/v1/notifications/**").hasAnyRole("ADMIN", "ANALYSTE");
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
