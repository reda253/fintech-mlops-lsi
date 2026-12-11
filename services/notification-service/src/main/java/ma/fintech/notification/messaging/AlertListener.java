package ma.fintech.notification.messaging;

import java.util.concurrent.atomic.AtomicReference;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import ma.fintech.common.events.EventEnvelope;
import ma.fintech.common.events.Topology;
import ma.fintech.common.messaging.IdempotentConsumer;
import ma.fintech.notification.api.NotificationResponse;
import ma.fintech.notification.domain.Notification;
import ma.fintech.notification.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code transaction.decided.review} / {@code .blocked} from the shared queue {@code notification.alerts}:
 * exactly one replica stores each event (duplicates skipped by {@link IdempotentConsumer}), then
 * re-broadcasts it on the {@code notifications.live} fanout so every replica pushes it to its SSE
 * clients (§3.4).
 * <p>
 * The re-broadcast is sent after the commit, directly and not through the outbox (D63): it is a live
 * push of data already stored, not a domain event. If it fails, it is logged and counted, never
 * thrown: the browser still sees the notification when it reloads the list.
 */
@Component
class AlertListener {

    private static final Logger log = LoggerFactory.getLogger(AlertListener.class);

    private final IdempotentConsumer idempotentConsumer;
    private final NotificationService notifications;
    private final RabbitTemplate rabbit;
    private final Counter publishFailures;

    AlertListener(IdempotentConsumer idempotentConsumer, NotificationService notifications,
                  RabbitTemplate rabbit, MeterRegistry meters) {
        this.idempotentConsumer = idempotentConsumer;
        this.notifications = notifications;
        this.rabbit = rabbit;
        this.publishFailures = Counter.builder("notification.live.publish.failures")
                .description("Stored notifications that could not be re-broadcast on notifications.live")
                .register(meters);
    }

    @RabbitListener(queues = Topology.NOTIFICATION_ALERTS_QUEUE)
    void onDecided(EventEnvelope event) {
        AtomicReference<Notification> stored = new AtomicReference<>();
        idempotentConsumer.handle(event, e -> stored.set(notifications.store(e)));
        if (stored.get() != null) {
            publishLive(NotificationResponse.of(stored.get()));
        }
    }

    private void publishLive(NotificationResponse notification) {
        try {
            rabbit.convertAndSend(Topology.NOTIFICATIONS_LIVE_EXCHANGE, "", notification);
        } catch (AmqpException e) {
            publishFailures.increment();
            log.warn("Notification {} stored but not pushed live: {}", notification.id(), e.toString());
        }
    }
}
