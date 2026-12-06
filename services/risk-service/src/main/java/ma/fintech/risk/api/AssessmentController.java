package ma.fintech.risk.api;

import java.util.UUID;

import ma.fintech.risk.api.RiskDtos.AssessmentResponse;
import ma.fintech.risk.service.AssessmentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read side of assessments, for the dashboard and analysts (ADMIN, ANALYSTE). */
@RestController
@RequestMapping("/api/v1/risk/assessments")
class AssessmentController {

    private final AssessmentService service;

    AssessmentController(AssessmentService service) {
        this.service = service;
    }

    @GetMapping("/{transactionId}")
    AssessmentResponse get(@PathVariable UUID transactionId) {
        return AssessmentResponse.of(service.get(transactionId));
    }
}
