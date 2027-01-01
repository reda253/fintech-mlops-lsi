package ma.fintech.common.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

/**
 * No database connection (pool exhausted after {@code connection-timeout}, or PostgreSQL down) is a
 * {@code 503} with {@code Retry-After}, not a {@code 500} (§9.5, D71): the request was fine and can be
 * sent again, which {@code POST /api/v1/transactions} allows thanks to {@code transNum}. Registered
 * only when spring-tx is on the classpath.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE - 1)
public class DatabaseUnavailableExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(DatabaseUnavailableExceptionHandler.class);

    @ExceptionHandler({CannotCreateTransactionException.class, DataAccessResourceFailureException.class,
            TransientDataAccessResourceException.class})
    ResponseEntity<ProblemDetail> unavailable(Exception ex, WebRequest request) {
        log.warn("Database unavailable: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(ProblemDetails.of(HttpStatus.SERVICE_UNAVAILABLE,
                        "The database is unavailable. Retry later.", request));
    }
}
