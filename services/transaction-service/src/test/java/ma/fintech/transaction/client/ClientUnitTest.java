package ma.fintech.transaction.client;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import ma.fintech.transaction.config.TransactionProperties.ServiceAccount;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ClientUnitTest {

    @Test
    void modelVersionIsQualifiedWithTheModelName() {
        assertThat(RiskClient.qualifiedVersion("fraud-detector", "8")).isEqualTo("fraud-detector:8");
        assertThat(RiskClient.qualifiedVersion("fraud-detector", "fraud-detector:8")).isEqualTo("fraud-detector:8");
        assertThat(RiskClient.qualifiedVersion(null, "8")).isEqualTo("8");
        assertThat(RiskClient.qualifiedVersion("fraud-detector", null)).isNull();
    }

    @Test
    void cacheKeyIsAHashNotTheCardNumber() {
        String key = CustomerClient.sha256("4613314721966");
        assertThat(key).hasSize(64).doesNotContain("4613314721966").isEqualTo(CustomerClient.sha256("4613314721966"));
    }

    @Test
    void serviceTokenIsReusedUntilAMinuteBeforeExpiry() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://auth");
        MockRestServiceServer auth = MockRestServiceServer.bindTo(builder).build();
        auth.expect(times(2), requestTo("http://auth/api/v1/auth/login"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"accessToken\":\"t\",\"expiresIn\":900}", MediaType.APPLICATION_JSON));
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-11-29T10:00:00Z"));
        Clock clock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };
        ServiceTokenProvider tokens = new ServiceTokenProvider(builder.build(), new ServiceAccount("svc", "secret-pwd"), clock);

        assertThat(tokens.token()).isEqualTo("t");
        now.set(now.get().plusSeconds(800));          // 14 min: still valid
        assertThat(tokens.token()).isEqualTo("t");
        now.set(now.get().plusSeconds(60));           // 14 min 20 s: inside the 1 min margin, renewed
        assertThat(tokens.token()).isEqualTo("t");

        auth.verify();
    }

    @Test
    void noServiceAccountFailsClearly() {
        ServiceTokenProvider tokens = new ServiceTokenProvider(RestClient.create(), new ServiceAccount("", ""),
                Clock.systemUTC());
        assertThatThrownBy(tokens::token).isInstanceOf(IllegalStateException.class).hasMessageContaining("TX_SERVICE_USERNAME");
    }

    @Test
    void secretsAreMaskedInToString() {
        assertThat(new ServiceAccount("svc", "secret-pwd").toString()).doesNotContain("secret-pwd");
        assertThat(new ServiceTokenProvider.LoginRequest("svc", "secret-pwd").toString()).doesNotContain("secret-pwd");
        assertThat(new CustomerClient.LookupRequest("4613314721966").toString()).doesNotContain("4613314721966");
    }
}
