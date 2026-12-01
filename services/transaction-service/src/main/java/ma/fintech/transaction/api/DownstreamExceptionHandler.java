package ma.fintech.transaction.api;

import ma.fintech.common.error.ProblemDetails;
import ma.fintech.transaction.client.CustomerUnavailableException;
import ma.fintech.transaction.client.UnknownCardException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

/** Card lookup failures (D33, D54) as Problem Details; everything else is handled by common. */
@RestControllerAdvice
class DownstreamExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(DownstreamExceptionHandler.class);

    @ExceptionHandler(UnknownCardException.class)
    ResponseEntity<ProblemDetail> unknownCard(UnknownCardException e, WebRequest request) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage(), request);
    }

    @ExceptionHandler(CustomerUnavailableException.class)
    ResponseEntity<ProblemDetail> customerUnavailable(CustomerUnavailableException e, WebRequest request) {
        log.warn("Card lookup failed: {}", e.getCause() == null ? e.toString() : e.getCause().toString());
        return problem(HttpStatus.SERVICE_UNAVAILABLE,
                "Card lookup unavailable, retry with the same transNum", request);
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail, WebRequest request) {
        return ResponseEntity.status(status).body(ProblemDetails.of(status, detail, request));
    }
}
