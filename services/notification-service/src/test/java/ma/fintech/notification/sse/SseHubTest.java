package ma.fintech.notification.sse;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import ma.fintech.notification.api.NotificationResponse;
import ma.fintech.notification.domain.NotificationType;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.assertj.core.api.Assertions.assertThat;

/** Emitter bookkeeping; the wire format is checked through MockMvc in NotificationApiTest. */
class SseHubTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final SseHub hub = new SseHub(60_000, meters);

    @Test
    void subscribersAreCountedInTheGauge() {
        hub.subscribe();
        hub.subscribe();

        assertThat(hub.clients()).isEqualTo(2);
        assertThat(meters.get("notification.sse.clients").gauge().value()).isEqualTo(2.0);
    }

    @Test
    void aClientThatCannotBeWrittenToIsDropped() {
        SseEmitter gone = hub.subscribe();
        hub.subscribe();
        gone.complete();   // any later send on it throws IllegalStateException

        hub.broadcast(notification());
        hub.heartbeat();

        assertThat(hub.clients()).isEqualTo(1);
    }

    @Test
    void shutdownCompletesEveryStream() {
        hub.subscribe();
        hub.subscribe();

        hub.completeAll();

        assertThat(hub.clients()).isZero();
    }

    private static NotificationResponse notification() {
        return new NotificationResponse(UUID.randomUUID(), NotificationType.BLOCAGE, UUID.randomUUID(),
                new BigDecimal("842.17"), "MODELE_CONFIANT", "m", false, Instant.now());
    }
}
