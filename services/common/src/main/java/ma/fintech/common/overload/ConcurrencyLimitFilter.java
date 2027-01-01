package ma.fintech.common.overload;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import ma.fintech.common.correlation.CorrelationId;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Bounded concurrency (§9.5, D71): at most {@code maxConcurrentRequests} requests run at once in this
 * pod. The next one gets an immediate {@code 503} Problem Details with {@code Retry-After: 1}
 * instead of waiting in a queue, so overload shows up as fast refusals, not as latency and memory
 * growth. Tomcat's own limits only close the connection, without any response.
 * <p>
 * {@code /actuator/**} is never limited: a refused liveness probe would restart a pod that is only
 * busy. Async dispatches (SSE after the first dispatch) are not filtered again, so an open stream
 * does not hold a permit.
 */
public class ConcurrencyLimitFilter extends OncePerRequestFilter {

    static final String RETRY_AFTER_SECONDS = "1";

    private final Semaphore permits;
    private final AtomicReference<Runnable> onRejected = new AtomicReference<>(() -> { });

    public ConcurrencyLimitFilter(int maxConcurrentRequests) {
        if (maxConcurrentRequests < 1) {
            throw new IllegalArgumentException("fintech.overload.max-concurrent-requests must be at least 1");
        }
        this.permits = new Semaphore(maxConcurrentRequests);
    }

    /** Called on every refusal; used to count them in {@code http_server_requests_rejected_total}. */
    public void onRejected(Runnable listener) {
        this.onRejected.set(listener);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith(request.getContextPath() + "/actuator/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!permits.tryAcquire()) {
            onRejected.get().run();
            reject(request, response);
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            permits.release();
        }
    }

    int availablePermits() {
        return permits.availablePermits();
    }

    /**
     * Written by hand: this runs before Spring MVC, so no message converter is involved, and it must
     * stay cheap since it is the path taken under overload.
     */
    private static void reject(HttpServletRequest request, HttpServletResponse response) throws IOException {
        StringBuilder json = new StringBuilder(256)
                .append("{\"type\":\"about:blank\",\"title\":\"Service Unavailable\",\"status\":503,")
                .append("\"detail\":\"The service is overloaded. Retry later.\",")
                .append("\"instance\":\"").append(escape(request.getRequestURI())).append('"');
        // Set by CorrelationIdFilter, which runs first; always a canonical UUID.
        CorrelationId.current().ifPresent(id ->
                json.append(",\"correlationId\":\"").append(escape(id)).append('"'));
        json.append('}');

        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(json.toString());
    }

    private static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
