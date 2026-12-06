package ma.fintech.risk.client;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import ma.fintech.common.http.CallerTokenInterceptor;
import ma.fintech.common.http.PooledHttp;
import ma.fintech.risk.config.RiskProperties.ProfileCache;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.RestClient;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.serverError;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

class CustomerProfileClientTest {

    static final WireMockServer customers = new WireMockServer(options().dynamicPort());

    private CustomerProfileClient client;

    @BeforeAll
    static void start() {
        customers.start();
    }

    @AfterAll
    static void stop() {
        customers.stop();
    }

    @BeforeEach
    void setUp() {
        customers.resetAll();
        HttpComponentsClientHttpRequestFactory factory =
                PooledHttp.factory(Duration.ofMillis(200), Duration.ofMillis(500), Duration.ofSeconds(30));
        CircuitBreaker breaker = CircuitBreaker.of("customer-service", CircuitBreakerConfig.ofDefaults());
        RestClient http = RestClient.builder().baseUrl(customers.baseUrl()).requestFactory(factory)
                .requestInterceptor(new CallerTokenInterceptor()).build();
        client = new CustomerProfileClient(http, factory::destroy, breaker, 1,
                new ProfileCache(Duration.ofMinutes(10), 1000), new SimpleMeterRegistry());
    }

    @AfterEach
    void tearDown() throws Exception {
        SecurityContextHolder.clearContext();
        client.close();
    }

    @Test
    void readsTheProfileWithTheCallerToken() {
        Jwt jwt = Jwt.withTokenValue("caller").header("alg", "RS256").subject("u")
                .claim("roles", List.of("SIMULATEUR")).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        UUID id = UUID.randomUUID();
        customers.stubFor(get(path(id)).willReturn(okJson(profile(id))));

        assertThat(client.profile(id)).hasValueSatisfying(p -> {
            assertThat(p.gender()).isEqualTo("M");
            assertThat(p.cityPop()).isEqualTo(4154);
            assertThat(p.lng()).isEqualTo(-81.17);
            assertThat(p.dob()).isEqualTo("1978-06-21");
        });
        customers.verify(getRequestedFor(path(id)).withHeader("Authorization", equalTo("Bearer caller")));
    }

    @Test
    void cachedProfileSurvivesAnOutage() {
        UUID id = UUID.randomUUID();
        customers.stubFor(get(path(id)).willReturn(okJson(profile(id))));
        assertThat(client.profile(id)).isPresent();

        customers.stubFor(get(path(id)).willReturn(serverError()));
        assertThat(client.profile(id)).isPresent();
        customers.verify(1, getRequestedFor(path(id)));
    }

    @Test
    void unknownCustomerIsNotRetried() {
        UUID id = UUID.randomUUID();
        customers.stubFor(get(path(id)).willReturn(notFound()));

        assertThat(client.profile(id)).isEmpty();
        customers.verify(1, getRequestedFor(path(id)));
    }

    @Test
    void serverErrorIsRetriedOnceThenGivesUp() {
        UUID id = UUID.randomUUID();
        customers.stubFor(get(path(id)).willReturn(serverError()));

        assertThat(client.profile(id)).isEmpty();
        customers.verify(2, getRequestedFor(path(id)));
    }

    @Test
    void incompleteProfileIsUnavailable() {
        UUID id = UUID.randomUUID();
        customers.stubFor(get(path(id)).willReturn(okJson("{\"customerId\":\"" + id + "\"}")));

        assertThat(client.profile(id)).isEmpty();
    }

    private static com.github.tomakehurst.wiremock.matching.UrlPattern path(UUID id) {
        return urlEqualTo("/internal/customers/" + id + "/risk-profile");
    }

    static String profile(UUID id) {
        return "{\"customerId\":\"" + id + "\",\"dob\":\"1978-06-21\",\"gender\":\"M\",\"cityPop\":4154,"
                + "\"lat\":36.08,\"long\":-81.17,\"state\":\"NC\"}";
    }
}
