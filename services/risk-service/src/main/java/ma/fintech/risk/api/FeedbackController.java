package ma.fintech.risk.api;

import java.time.Instant;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ma.fintech.risk.service.FeedbackService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Simulated chargebacks: the true label, sent after a delay (D19, SIMULATEUR only). */
@RestController
@RequestMapping("/api/v1/risk/feedback")
class FeedbackController {

    private final FeedbackService service;

    FeedbackController(FeedbackService service) {
        this.service = service;
    }

    /** Idempotent on {@code transNum}: the first label wins. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    void receive(@Valid @RequestBody FeedbackRequest request) {
        service.receive(request.transNum(), request.isFraud(), request.reportedAt());
    }

    /** {@code FeedbackRequest} of contracts/risk-service.yaml. */
    record FeedbackRequest(@NotBlank @Size(max = 64) String transNum, @NotNull Boolean isFraud, Instant reportedAt) {
    }
}
