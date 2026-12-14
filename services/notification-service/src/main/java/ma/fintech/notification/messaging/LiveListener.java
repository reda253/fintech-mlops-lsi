package ma.fintech.notification.messaging;

import ma.fintech.notification.api.NotificationResponse;
import ma.fintech.notification.sse.SseHub;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/** Every replica gets every stored notification from the fanout and pushes it to its own SSE clients. */
@Component
class LiveListener {

    private final SseHub hub;

    LiveListener(SseHub hub) {
        this.hub = hub;
    }

    @RabbitListener(queues = "#{liveQueue.name}")
    void onLive(NotificationResponse notification) {
        hub.broadcast(notification);
    }
}
