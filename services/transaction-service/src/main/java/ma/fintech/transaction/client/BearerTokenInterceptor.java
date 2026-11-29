package ma.fintech.transaction.client;

import java.io.IOException;
import java.util.Optional;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.AbstractOAuth2TokenAuthenticationToken;

/**
 * Sends the caller's JWT to customer-service and risk-service ({@code /internal/**} accepts any
 * valid token, D33, D34). Outside a request (the re-evaluation job) there is no caller, so the
 * service account's token is used instead (D55).
 */
public class BearerTokenInterceptor implements ClientHttpRequestInterceptor {

    private final ServiceTokenProvider serviceTokens;

    public BearerTokenInterceptor(ServiceTokenProvider serviceTokens) {
        this.serviceTokens = serviceTokens;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        request.getHeaders().setBearerAuth(callerToken().orElseGet(serviceTokens::token));
        return execution.execute(request, body);
    }

    static Optional<String> callerToken() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof AbstractOAuth2TokenAuthenticationToken<?> token) {
            return Optional.of(token.getToken().getTokenValue());
        }
        return Optional.empty();
    }
}
