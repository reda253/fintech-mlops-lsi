package ma.fintech.risk.api;

import java.time.Instant;

import jakarta.validation.Valid;
import ma.fintech.risk.api.RiskDtos.AssessRequest;
import ma.fintech.risk.api.RiskDtos.AssessmentResponse;
import ma.fintech.risk.domain.Label;
import ma.fintech.risk.service.AssessmentService;
import ma.fintech.risk.service.FeedbackService;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Called by transaction-service (assess) and the ML pipeline (labels); never routed by the gateway. Any valid JWT is accepted (the
 * propagated caller token), callers are restricted by NetworkPolicy (D33, D34).
 */
@RestController
@RequestMapping("/internal/risk")
class InternalRiskController {

    private final AssessmentService service;
    private final FeedbackService feedback;

    InternalRiskController(AssessmentService service, FeedbackService feedback) {
        this.service = service;
        this.feedback = feedback;
    }

    /** Always a decision, possibly REVUE in fail-safe mode. Idempotent on {@code transactionId}. */
    @PostMapping("/assess")
    AssessmentResponse assess(@Valid @RequestBody AssessRequest request) {
        return AssessmentResponse.of(service.assess(request.toSubject()));
    }

    /** Labels usable at or after {@code since}, oldest first; {@code sort} is ignored. */
    @GetMapping("/labels")
    PagedModel<Label> labels(@RequestParam(required = false) Instant since, Pageable pageable) {
        return new PagedModel<>(feedback.labels(since, pageable));
    }
}
