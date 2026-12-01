package ma.fintech.transaction.api;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.Valid;
import ma.fintech.transaction.api.TransactionDtos.CreateTransactionRequest;
import ma.fintech.transaction.api.TransactionDtos.TransactionResponse;
import ma.fintech.transaction.domain.TransactionStatus;
import ma.fintech.transaction.service.TransactionService;
import ma.fintech.transaction.service.TransactionService.Created;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** contracts/transaction-service.yaml. Roles (contracts/gateway-routes.md) are in {@code TransactionConfig}. */
@RestController
@RequestMapping("/api/v1/transactions")
class TransactionController {

    /** Sortable properties; anything else is a 400 rather than a query on an arbitrary column. */
    static final Set<String> SORTABLE = Set.of("transDateTime", "amount", "status", "createdAt", "updatedAt");

    private final TransactionService transactions;

    TransactionController(TransactionService transactions) {
        this.transactions = transactions;
    }

    /**
     * 201 decided, 200 replay of a known {@code transNum} (nothing created), 202 accepted but still
     * {@code EN_ATTENTE} because risk-service is unavailable.
     */
    @PostMapping
    ResponseEntity<TransactionResponse> create(@Valid @RequestBody CreateTransactionRequest request) {
        Created created = transactions.create(request.toCommand());
        TransactionResponse body = TransactionResponse.from(created.transaction());
        return switch (created.outcome()) {
            case DECIDED -> ResponseEntity.created(URI.create("/api/v1/transactions/" + body.id())).body(body);
            case REPLAYED -> ResponseEntity.ok(body);
            case PENDING -> ResponseEntity.accepted().body(body);
        };
    }

    @GetMapping
    PagedModel<TransactionResponse> list(@RequestParam(required = false) TransactionStatus status,
                                         @RequestParam(required = false) UUID customerId,
                                         @RequestParam(required = false) String from,
                                         @RequestParam(required = false) String to,
                                         @RequestParam(required = false) BigDecimal minAmount,
                                         @RequestParam(required = false) BigDecimal maxAmount,
                                         Pageable pageable) {
        for (Sort.Order order : pageable.getSort()) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: " + SORTABLE);
            }
        }
        if (isNegative(minAmount) || isNegative(maxAmount)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "minAmount and maxAmount must be >= 0");
        }
        return new PagedModel<>(transactions.search(status, customerId, dateTime("from", from), dateTime("to", to),
                minAmount, maxAmount, pageable).map(TransactionResponse::from));
    }

    @GetMapping("/{id}")
    TransactionResponse get(@PathVariable UUID id) {
        return TransactionResponse.from(transactions.get(id));
    }

    private static boolean isNegative(BigDecimal value) {
        return value != null && value.signum() < 0;
    }

    /**
     * {@code transDateTime} is a Sparkov local time with no zone. A filter may be given with or without
     * an offset; with one, its wall-clock part is compared, the offset is ignored.
     */
    static LocalDateTime dateTime(String name, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException notLocal) {
            try {
                return OffsetDateTime.parse(value).toLocalDateTime();
            } catch (DateTimeParseException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "'" + name + "' must be an ISO date-time, e.g. 2020-07-14T02:13:45");
            }
        }
    }
}
