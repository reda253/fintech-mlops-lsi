package ma.fintech.notification.sse;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import ma.fintech.notification.api.NotificationResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The SSE clients connected to <em>this</em> replica. Every replica receives every notification from
 * the {@code notifications.live} fanout and pushes it to its own clients (§3.4).
 * <ul>
 *   <li>{@code event: notification}, {@code id: <notification id>}, {@code data: <Notification JSON>};</li>
 *   <li>a {@code : ping} comment every 15 s so proxies do not close an idle stream;</li>
 *   <li>a client that cannot be written to is dropped; the browser reconnects and reloads the list;</li>
 *   <li>on shutdown every stream is completed, so graceful shutdown is not held by open streams.</li>
 * </ul>
 */
@Component
public class SseHub {

    static final String EVENT_NAME = "notification";
    static final String PING = "ping";

    private static final Logger log = LoggerFactory.getLogger(SseHub.class);

    private final Set<SseEmitter> emitters = ConcurrentHashMap.newKeySet();
    private final long timeoutMs;

    public SseHub(@Value("${notification.sse.timeout-ms:1800000}") long timeoutMs, MeterRegistry meters) {
        this.timeoutMs = timeoutMs;
        Gauge.builder("notification.sse.clients", emitters, Set::size)
                .description("SSE clients connected to this replica")
                .register(meters);
    }

    /** Opens a stream. The first comment flushes the headers, so the client knows it is connected. */
    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(timeoutMs);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> {
            emitters.remove(emitter);
            emitter.complete();
        });
        emitter.onError(error -> emitters.remove(emitter));
        emitters.add(emitter);
        send(emitter, SseEmitter.event().comment("connected"));
        return emitter;
    }

    public void broadcast(NotificationResponse notification) {
        SseEmitter.SseEventBuilder event = SseEmitter.event()
                .name(EVENT_NAME)
                .id(notification.id().toString())
                .data(notification, MediaType.APPLICATION_JSON);
        emitters.forEach(emitter -> send(emitter, event));
    }

    @Scheduled(fixedDelayString = "${notification.sse.heartbeat-ms:15000}",
            initialDelayString = "${notification.sse.heartbeat-ms:15000}")
    public void heartbeat() {
        SseEmitter.SseEventBuilder ping = SseEmitter.event().comment(PING);
        emitters.forEach(emitter -> send(emitter, ping));
    }

    /** Before the web server's graceful shutdown starts (it runs in the lifecycle stop that follows). */
    @EventListener(ContextClosedEvent.class)
    public void completeAll() {
        emitters.forEach(SseEmitter::complete);
        emitters.clear();
    }

    public int clients() {
        return emitters.size();
    }

    private void send(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            // Client gone (broken pipe) or emitter already completed: forget it.
            log.debug("Dropping SSE client: {}", e.toString());
            emitters.remove(emitter);
            emitter.completeWithError(e);
        }
    }
}
