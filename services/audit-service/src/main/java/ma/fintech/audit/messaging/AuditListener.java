package ma.fintech.audit.messaging;

import ma.fintech.audit.service.AuditRecorder;
import ma.fintech.common.events.EventEnvelope;
import ma.fintech.common.events.Topology;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * Every domain event ({@code audit.all}, binding {@code #}) becomes one audit trace (§3.4). The
 * message is acked only once the row is committed; on failure it is retried, then dead-lettered to
 * {@code audit.all.dlq} (contracts/events.md, rule 4).
 */
@Component
class AuditListener {

    private final AuditRecorder recorder;

    AuditListener(AuditRecorder recorder) {
        this.recorder = recorder;
    }

    @RabbitListener(queues = Topology.AUDIT_QUEUE)
    void onEvent(EventEnvelope event) {
        recorder.record(event);
    }
}
