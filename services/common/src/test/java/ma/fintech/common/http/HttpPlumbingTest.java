package ma.fintech.common.http;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class HttpPlumbingTest {

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void forwardsTheCallerJwt() {
        Jwt jwt = Jwt.withTokenValue("caller-token").header("alg", "RS256").subject("u")
                .claim("roles", List.of("SIMULATEUR")).issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));

        RestClient.Builder builder = RestClient.builder().requestInterceptor(new CallerTokenInterceptor());
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/x")).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer caller-token"))
                .andRespond(withSuccess());

        builder.build().get().uri("/x").retrieve().toBodilessEntity();
        server.verify();
    }

    @Test
    void sendsNoTokenWithoutAJwtCaller() {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("u", "p"));

        RestClient.Builder builder = RestClient.builder().requestInterceptor(new CallerTokenInterceptor());
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("/x")).andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
                .andRespond(withSuccess());

        builder.build().get().uri("/x").retrieve().toBodilessEntity();
        server.verify();
        assertThat(CallerTokenInterceptor.callerToken()).isEmpty();
    }

    @Test
    void buildsAPooledFactory() throws Exception {
        HttpComponentsClientHttpRequestFactory factory =
                PooledHttp.factory(Duration.ofMillis(200), Duration.ofMillis(800), Duration.ofSeconds(30));
        assertThat(factory.getHttpClient()).isNotNull();
        factory.destroy();
    }
}
