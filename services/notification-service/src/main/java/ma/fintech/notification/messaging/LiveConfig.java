package ma.fintech.notification.messaging;

import ma.fintech.common.events.Topology;
import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.Base64UrlNamingStrategy;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * This replica's own queue on the {@code notifications.live} fanout (D64): non-durable, exclusive,
 * auto-delete, named {@code notification.live.<random>} by the client so Spring re-declares it under
 * the same name after a broker reconnect. It disappears with the replica; nothing is lost, the
 * notifications are already stored.
 */
@Configuration(proxyBeanMethods = false)
class LiveConfig {

    @Bean
    AnonymousQueue liveQueue() {
        return new AnonymousQueue(new Base64UrlNamingStrategy("notification.live."));
    }

    @Bean
    Binding liveBinding(AnonymousQueue liveQueue) {
        return BindingBuilder.bind(liveQueue).to(new FanoutExchange(Topology.NOTIFICATIONS_LIVE_EXCHANGE));
    }
}
