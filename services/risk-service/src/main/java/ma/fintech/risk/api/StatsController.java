package ma.fintech.risk.api;

import java.time.Instant;

import ma.fintech.risk.api.RiskDtos.StatsResponse;
import ma.fintech.risk.service.AssessmentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Approval, review and block rates for the dashboard (ADMIN, ANALYSTE). */
@RestController
@RequestMapping("/api/v1/risk/stats")
class StatsController {

    private final AssessmentService service;

    StatsController(AssessmentService service) {
        this.service = service;
    }

    /** {@code from} inclusive, {@code to} exclusive, on {@code assessedAt}; both optional. */
    @GetMapping
    StatsResponse stats(@RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to) {
        return StatsResponse.of(service.stats(from, to));
    }
}
