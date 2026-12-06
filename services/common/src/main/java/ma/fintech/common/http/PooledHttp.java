package ma.fintech.common.http;

import java.time.Duration;

import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;

/**
 * One connection pool per downstream service, with its own timeouts. Connections live at most
 * {@code timeToLive} (30 s): a K8s Service balances connections, not requests, so a long-lived pool
 * would stick to the pods that were up when it opened (§9.6). Automatic retries are off: the few
 * retries §3.6 allows are done by the caller, which knows which failures are safe to repeat (D60).
 */
public final class PooledHttp {

    private PooledHttp() {
    }

    public static HttpComponentsClientHttpRequestFactory factory(Duration connectTimeout, Duration readTimeout,
                                                                 Duration timeToLive) {
        ConnectionConfig connection = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.of(connectTimeout))
                .setSocketTimeout(Timeout.of(readTimeout))
                .setTimeToLive(TimeValue.of(timeToLive))
                .build();
        PoolingHttpClientConnectionManager pool = PoolingHttpClientConnectionManagerBuilder.create()
                .setDefaultConnectionConfig(connection)
                .setMaxConnTotal(200)
                .setMaxConnPerRoute(100)
                .build();
        RequestConfig request = RequestConfig.custom()
                .setResponseTimeout(Timeout.of(readTimeout))
                .setConnectionRequestTimeout(Timeout.of(connectTimeout))
                .build();
        CloseableHttpClient http = HttpClients.custom()
                .setConnectionManager(pool)
                .setDefaultRequestConfig(request)
                .disableAutomaticRetries()
                .evictExpiredConnections()
                .build();
        return new HttpComponentsClientHttpRequestFactory(http);
    }
}
