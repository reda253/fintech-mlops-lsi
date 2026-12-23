package ma.fintech.common.overload;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;
import ma.fintech.common.correlation.CorrelationId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConcurrencyLimitFilterTest {

    private static final String CORRELATION_ID = "3f1c2b4a-9d8e-4f00-a1b2-c3d4e5f60718";

    private final ConcurrencyLimitFilter filter = new ConcurrencyLimitFilter(1);

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    /** The second request arrives while the first one still holds the only permit. */
    @Test
    void requestOverTheLimitGets503ProblemDetail() throws Exception {
        MDC.put(CorrelationId.MDC_KEY, CORRELATION_ID);
        AtomicInteger rejected = new AtomicInteger();
        filter.onRejected(rejected::incrementAndGet);
        MockHttpServletResponse second = new MockHttpServletResponse();
        AtomicReference<Boolean> secondReachedController = new AtomicReference<>(false);

        filter.doFilter(request("/api/v1/transactions"), new MockHttpServletResponse(), (req, res) ->
                filter.doFilter(request("/api/v1/transactions"), second,
                        (r, s) -> secondReachedController.set(true)));

        assertThat(secondReachedController.get()).isFalse();
        assertThat(second.getStatus()).isEqualTo(503);
        assertThat(second.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(second.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(second.getContentAsString())
                .contains("\"status\":503")
                .contains("\"instance\":\"/api/v1/transactions\"")
                .contains("\"correlationId\":\"" + CORRELATION_ID + "\"");
        assertThat(rejected).hasValue(1);
        assertThat(filter.availablePermits()).isEqualTo(1);
    }

    /** A refused liveness probe would make Kubernetes restart a pod that is only busy. */
    @Test
    void probesAreNeverLimited() throws Exception {
        MockHttpServletResponse probe = new MockHttpServletResponse();

        filter.doFilter(request("/api/v1/transactions"), new MockHttpServletResponse(), (req, res) ->
                filter.doFilter(request("/actuator/health/liveness"), probe, new MockFilterChain()));

        assertThat(probe.getStatus()).isEqualTo(200);
    }

    @Test
    void permitIsReleasedWhenTheRequestFails() {
        MockHttpServletRequest request = request("/api/v1/transactions");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain failing = (req, res) -> {
            throw new IllegalStateException("boom");
        };

        assertThatThrownBy(() -> filter.doFilter(request, response, failing))
                .isInstanceOf(IllegalStateException.class);

        assertThat(filter.availablePermits()).isEqualTo(1);
    }

    @Test
    void requestPathIsEscapedInTheBody() throws Exception {
        ConcurrencyLimitFilter full = new ConcurrencyLimitFilter(1);
        MockHttpServletResponse rejected = new MockHttpServletResponse();

        full.doFilter(request("/x"), new MockHttpServletResponse(), (req, res) ->
                full.doFilter(request("/a\"b\\c"), rejected, new MockFilterChain()));

        assertThat(rejected.getContentAsString()).contains("\"instance\":\"/a\\\"b\\\\c\"");
    }

    @Test
    void limitMustBePositive() {
        assertThatThrownBy(() -> new ConcurrencyLimitFilter(0)).isInstanceOf(IllegalArgumentException.class);
    }

    private static MockHttpServletRequest request(String uri) {
        return new MockHttpServletRequest("POST", uri);
    }
}
