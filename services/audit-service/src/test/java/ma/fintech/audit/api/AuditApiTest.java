package ma.fintech.audit.api;

import java.time.Instant;
import java.util.UUID;

import ma.fintech.audit.AuditIntegrationTest;
import ma.fintech.audit.service.AuditRecorder;
import ma.fintech.common.events.EventEnvelope;
import ma.fintech.common.events.EventTypes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET /api/v1/audit} (contracts/audit-service.yaml): ADMIN only, newest first, filters, paging.
 * Rows are written through the real {@link AuditRecorder}, as {@code audit_user}.
 */
class AuditApiTest extends AuditIntegrationTest {

    private static final String AUDIT = "/api/v1/audit";
    private static final Instant T0 = Instant.parse("2026-11-20T14:00:00Z");

    @Autowired MockMvc mvc;
    @Autowired AuditRecorder recorder;
    @Autowired JsonMapper json;

    private final UUID correlation = UUID.randomUUID();
    private UUID blocked;
    private UUID review;

    @BeforeEach
    void seed() throws Exception {
        truncateAsSuperuser();
        given(jwtDecoder.decode(anyString())).willAnswer(call -> switch (call.<String>getArgument(0)) {
            case "ADMIN", "ANALYSTE", "SIMULATEUR" -> jwt(call.getArgument(0));
            default -> throw new BadJwtException("bad signature");
        });

        record(EventTypes.TRANSACTION_APPROVED, 0, "system", null, "{\"transactionId\": \"t-1\"}");
        record(EventTypes.TRANSACTION_REVIEW, 60, "system", null, "{\"transactionId\": \"t-2\", \"reviewId\": \"r-2\"}");
        blocked = record(EventTypes.TRANSACTION_BLOCKED, 120, "system", correlation,
                "{\"transactionId\": \"t-3\", \"amount\": 842.17, \"modelVersion\": \"fraud-detector:8\"}");
        review = record(EventTypes.REVIEW_COMPLETED, 180, "analyste1", null, "{\"reviewId\": \"r-2\", \"transactionId\": \"t-2\"}");
        record(EventTypes.LOGIN_SUCCEEDED, 240, "admin", null, "{\"userId\": \"u-1\", \"username\": \"admin\"}");
    }

    // ---- security

    @Test
    void noTokenIs401() throws Exception {
        mvc.perform(get(AUDIT)).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAdminsMayReadTheLog() throws Exception {
        mvc.perform(as("ANALYSTE", get(AUDIT))).andExpect(status().isForbidden());
        mvc.perform(as("SIMULATEUR", get(AUDIT))).andExpect(status().isForbidden());
    }

    @Test
    void thereIsNoWriteEndpoint() throws Exception {
        mvc.perform(as("ADMIN", post(AUDIT).contentType("application/json").content("{}")))
                .andExpect(status().isMethodNotAllowed());
    }

    // ---- list

    @Test
    void listsNewestFirstWithThePayloadAsAnObject() throws Exception {
        search()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.content[0].type").value(EventTypes.LOGIN_SUCCEEDED))
                .andExpect(jsonPath("$.content[0].entityType").value("USER"))
                .andExpect(jsonPath("$.content[2].eventId").value(blocked.toString()))
                .andExpect(jsonPath("$.content[2].producer").value("transaction-service"))
                .andExpect(jsonPath("$.content[2].entityType").value("TRANSACTION"))
                .andExpect(jsonPath("$.content[2].entityId").value("t-3"))
                .andExpect(jsonPath("$.content[2].actor").value("system"))
                .andExpect(jsonPath("$.content[2].modelVersion").value("fraud-detector:8"))
                .andExpect(jsonPath("$.content[2].correlationId").value(correlation.toString()))
                .andExpect(jsonPath("$.content[2].payload.amount").value(842.17))
                .andExpect(jsonPath("$.content[2].occurredAt").value("2026-11-20T14:02:00Z"))
                .andExpect(jsonPath("$.content[2].receivedAt").isNotEmpty())
                .andExpect(jsonPath("$.content[4].type").value(EventTypes.TRANSACTION_APPROVED))
                .andExpect(jsonPath("$.page.totalElements").value(5))
                .andExpect(jsonPath("$.page.totalPages").value(1));
    }

    @Test
    void typeMatchesExactlyOrAsADotPrefix() throws Exception {
        search("type", "transaction.decided")
                .andExpect(jsonPath("$.content[*].type").value(containsInAnyOrder(
                        EventTypes.TRANSACTION_APPROVED, EventTypes.TRANSACTION_REVIEW, EventTypes.TRANSACTION_BLOCKED)));
        search("type", EventTypes.REVIEW_COMPLETED).andExpect(jsonPath("$.page.totalElements").value(1));
        search("type", "transaction.dec").andExpect(jsonPath("$.page.totalElements").value(0));
        search("type", "transaction_decided").andExpect(jsonPath("$.page.totalElements").value(0));
        search("type", "%").andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void filtersByActorEntityAndCorrelation() throws Exception {
        search("actor", "analyste1")
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].eventId").value(review.toString()));
        search("entityId", "r-2")
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].entityType").value("REVIEW"));
        search("correlationId", correlation.toString())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].eventId").value(blocked.toString()));
    }

    @Test
    void periodIsFromInclusiveToExclusive() throws Exception {
        mvc.perform(as("ADMIN", get(AUDIT).param("from", "2026-11-20T14:01:00Z").param("to", "2026-11-20T14:03:00Z")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].type").value(containsInAnyOrder(
                        EventTypes.TRANSACTION_REVIEW, EventTypes.TRANSACTION_BLOCKED)));
    }

    @Test
    void pagesAndSortsByAllowedFieldsOnly() throws Exception {
        mvc.perform(as("ADMIN", get(AUDIT).param("size", "2").param("page", "1").param("sort", "occurredAt,asc")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].eventId").value(blocked.toString()))
                .andExpect(jsonPath("$.page.number").value(1))
                .andExpect(jsonPath("$.page.size").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(3));
        search("sort", "receivedAt,desc").andExpect(status().isOk());
        search("sort", "actor").andExpect(status().isBadRequest());
    }

    @Test
    void badParametersAre400ProblemDetails() throws Exception {
        search("correlationId", "not-a-uuid").andExpect(status().isBadRequest());
        search("from", "yesterday").andExpect(status().isBadRequest());
        mvc.perform(as("ADMIN", get(AUDIT).param("from", "2026-11-21T00:00:00Z").param("to", "2026-11-20T00:00:00Z")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    private UUID record(String type, int secondsAfterT0, String actor, UUID correlationId, String payload) {
        UUID eventId = UUID.randomUUID();
        recorder.record(new EventEnvelope(eventId, type, 1, T0.plusSeconds(secondsAfterT0),
                correlationId == null ? null : correlationId.toString(),
                type.startsWith("auth") ? "auth-service" : "transaction-service", actor, json.readTree(payload)));
        return eventId;
    }

    private ResultActions search(String... params) throws Exception {
        MockHttpServletRequestBuilder request = get(AUDIT);
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mvc.perform(as("ADMIN", request));
    }

    private static MockHttpServletRequestBuilder as(String role, MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + role);
    }
}
