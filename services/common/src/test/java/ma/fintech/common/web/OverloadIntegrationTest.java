package ma.fintech.common.web;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import ma.fintech.common.correlation.CorrelationId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The limiter as it is wired in a service: after the correlation filter, before Spring Security,
 * probes exempt. One permit, held by a slow request, so the next one is refused.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "fintech.overload.max-concurrent-requests=1"})
@AutoConfigureMockMvc
class OverloadIntegrationTest {

    private static final String CORRELATION_ID = "3f1c2b4a-9d8e-4f00-a1b2-c3d4e5f60718";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    JwtDecoder jwtDecoder;

    @Test
    void requestOverTheLimitIs503ButProbesStillAnswer() throws Exception {
        given(jwtDecoder.decode(anyString())).willReturn(jwt());
        CompletableFuture<MvcResult> slow = CompletableFuture.supplyAsync(() -> {
            try {
                return mvc.perform(get("/api/v1/test/slow").header(HttpHeaders.AUTHORIZATION, "Bearer admin"))
                        .andReturn();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        try {
            assertThat(TestApplication.SLOW_STARTED.await(10, TimeUnit.SECONDS)).isTrue();

            // Refused before Spring Security: no token needed to be told to come back later.
            mvc.perform(get("/api/v1/test/me").header(CorrelationId.HEADER, CORRELATION_ID))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(HttpHeaders.RETRY_AFTER, "1"))
                    .andExpect(header().string(CorrelationId.HEADER, CORRELATION_ID))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(503))
                    .andExpect(jsonPath("$.correlationId").value(CORRELATION_ID));

            mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        } finally {
            TestApplication.SLOW_RELEASE.countDown();
        }

        assertThat(slow.get(10, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(200);
        // The permit came back: the next request goes through again (401: no token).
        mvc.perform(get("/api/v1/test/me")).andExpect(status().isUnauthorized());
    }

    private static Jwt jwt() {
        return Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("user-1")
                .claim("roles", List.of("ADMIN"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(900))
                .build();
    }
}
