package ma.fintech.audit.api;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import ma.fintech.audit.repository.AuditEventRepository;
import ma.fintech.audit.repository.AuditSpecs;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

/** Read-only search of the audit log (contracts/audit-service.yaml), ADMIN only. No write endpoint. */
@RestController
@RequestMapping("/api/v1/audit")
class AuditController {

    private static final Set<String> SORTABLE = Set.of("occurredAt", "receivedAt");

    private final AuditEventRepository events;
    private final JsonMapper json;

    AuditController(AuditEventRepository events, JsonMapper json) {
        this.events = events;
        this.json = json;
    }

    /** Newest first by default; {@code from} inclusive, {@code to} exclusive, both on {@code occurredAt}. */
    @GetMapping
    PagedModel<AuditEventResponse> search(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String entityId,
            @RequestParam(required = false) UUID correlationId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @PageableDefault(sort = "occurredAt", direction = Sort.Direction.DESC) Pageable pageable) {
        for (Sort.Order order : pageable.getSort()) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: " + SORTABLE);
            }
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'from' must not be after 'to'");
        }
        return new PagedModel<>(events
                .findAll(AuditSpecs.matching(blankToNull(type), blankToNull(actor), blankToNull(entityId),
                        correlationId, from, to), pageable)
                .map(event -> AuditEventResponse.of(event, json)));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
