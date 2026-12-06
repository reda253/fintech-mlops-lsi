package ma.fintech.transaction.client;

import java.io.IOException;

import ma.fintech.common.http.CallerTokenInterceptor;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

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
        request.getHeaders().setBearerAuth(CallerTokenInterceptor.callerToken().orElseGet(serviceTokens::token));
        return execution.execute(request, body);
    }
}
