package ma.fintech.risk.api;

import jakarta.validation.Valid;
import ma.fintech.risk.api.RiskDtos.AssessRequest;
import ma.fintech.risk.api.RiskDtos.AssessmentResponse;
import ma.fintech.risk.service.AssessmentService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Called by transaction-service only; never routed by the gateway. Any valid JWT is accepted (the
 * propagated caller token), callers are restricted by NetworkPolicy (D33, D34).
 */
@RestController
@RequestMapping("/internal/risk")
class InternalRiskController {

    private final AssessmentService service;

    InternalRiskController(AssessmentService service) {
        this.service = service;
    }

    /** Always a decision, possibly REVUE in fail-safe mode. Idempotent on {@code transactionId}. */
    @PostMapping("/assess")
    AssessmentResponse assess(@Valid @RequestBody AssessRequest request) {
        return AssessmentResponse.of(service.assess(request.toSubject()));
    }
}
