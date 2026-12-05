package ma.fintech.transaction.client;

import java.time.Duration;

import ma.fintech.transaction.config.TransactionProperties.Client;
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
 * would stick to the pods that were up when it opened (§9.6). Automatic retries are off: §3.6 says
 * "no retry" on these calls.
 */
public final class PooledHttp {

    private PooledHttp() {
    }

    public static HttpComponentsClientHttpRequestFactory factory(Client client, Duration timeToLive) {
        ConnectionConfig connection = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.of(client.connectTimeout()))
                .setSocketTimeout(Timeout.of(client.readTimeout()))
                .setTimeToLive(TimeValue.of(timeToLive))
                .build();
        PoolingHttpClientConnectionManager pool = PoolingHttpClientConnectionManagerBuilder.create()
                .setDefaultConnectionConfig(connection)
                .setMaxConnTotal(200)
                .setMaxConnPerRoute(100)
                .build();
        RequestConfig request = RequestConfig.custom()
                .setResponseTimeout(Timeout.of(client.readTimeout()))
                .setConnectionRequestTimeout(Timeout.of(client.connectTimeout()))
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
