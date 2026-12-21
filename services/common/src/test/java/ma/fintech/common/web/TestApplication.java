package ma.fintech.common.web;

import java.sql.SQLTransientConnectionException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import ma.fintech.common.security.AuthorizationRules;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** A fake service: the common auto-configurations plus a few endpoints that exercise them. */
@SpringBootApplication
class TestApplication {

    /** One-shot: used once by {@code OverloadIntegrationTest}. */
    static final CountDownLatch SLOW_STARTED = new CountDownLatch(1);
    static final CountDownLatch SLOW_RELEASE = new CountDownLatch(1);

    @Bean
    AuthorizationRules adminRules() {
        return rules -> rules.requestMatchers("/api/v1/test/admin").hasRole("ADMIN");
    }

    record Item(@NotBlank String name, @Positive int amount) {
    }

    @RestController
    static class TestEndpoints {

        @GetMapping({"/actuator/health/liveness", "/actuator/health/readiness", "/actuator/prometheus"})
        Map<String, String> probe() {
            return Map.of("status", "UP");
        }

        @GetMapping({"/api/v1/test/me", "/api/v1/test/admin"})
        List<String> authorities(Authentication authentication) {
            return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        }

        @PostMapping("/api/v1/test/items")
        Item create(@Valid @RequestBody Item item) {
            return item;
        }

        @GetMapping("/api/v1/test/missing")
        void missing() {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Customer 42 not found");
        }

        @GetMapping("/api/v1/test/stale")
        void stale() {
            throw new org.springframework.dao.OptimisticLockingFailureException("row changed");
        }

        @GetMapping("/api/v1/test/db-down")
        void dbDown() {
            throw new CannotCreateTransactionException(
                    "Could not open JPA EntityManager for transaction",
                    new SQLTransientConnectionException("HikariPool-1 - Connection is not available"));
        }

        /** Holds its request until the test releases it, to keep the only permit taken. */
        @GetMapping("/api/v1/test/slow")
        String slow() throws InterruptedException {
            SLOW_STARTED.countDown();
            if (!SLOW_RELEASE.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("slow request was never released");
            }
            return "done";
        }

        @GetMapping("/api/v1/test/boom")
        void boom() {
            throw new IllegalStateException("jdbc:postgresql://secret-host password=hunter2");
        }
    }
}
