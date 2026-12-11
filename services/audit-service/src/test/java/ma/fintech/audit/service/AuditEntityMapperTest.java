package ma.fintech.audit.service;

import java.util.UUID;

import ma.fintech.audit.domain.EntityType;
import ma.fintech.audit.service.AuditEntityMapper.Entity;
import ma.fintech.common.events.EventTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Event type → indexed columns of audit_events (D65). */
class AuditEntityMapperTest {

    private static final JsonMapper JSON = new JsonMapper();

    @ParameterizedTest
    @ValueSource(strings = {EventTypes.TRANSACTION_APPROVED, EventTypes.TRANSACTION_REVIEW, EventTypes.TRANSACTION_BLOCKED})
    void decidedTransactionIsAboutTheTransaction(String type) {
        String id = UUID.randomUUID().toString();

        Entity entity = AuditEntityMapper.entityOf(type,
                json("{\"transactionId\":\"" + id + "\",\"modelVersion\":\"fraud-detector:8\",\"reviewId\":null}"));

        assertThat(entity).isEqualTo(new Entity(EntityType.TRANSACTION, id, "fraud-detector:8"));
    }

    @Test
    void modelVersionIsNullWhenTheModelWasDown() {
        Entity entity = AuditEntityMapper.entityOf(EventTypes.TRANSACTION_REVIEW,
                json("{\"transactionId\":\"t1\",\"reason\":\"ML_INDISPONIBLE\",\"modelVersion\":null}"));

        assertThat(entity).isEqualTo(new Entity(EntityType.TRANSACTION, "t1", null));
    }

    @Test
    void completedReviewIsAboutTheReview() {
        Entity entity = AuditEntityMapper.entityOf(EventTypes.REVIEW_COMPLETED,
                json("{\"reviewId\":\"r1\",\"transactionId\":\"t1\",\"analyst\":\"analyste1\",\"modelVersion\":\"fraud-detector:8\"}"));

        assertThat(entity).isEqualTo(new Entity(EntityType.REVIEW, "r1", "fraud-detector:8"));
    }

    @ParameterizedTest
    @ValueSource(strings = {EventTypes.LOGIN_SUCCEEDED, EventTypes.LOGIN_FAILED})
    void loginIsAboutTheUserWithoutModel(String type) {
        Entity entity = AuditEntityMapper.entityOf(type, json("{\"userId\":\"u1\",\"username\":\"admin\"}"));

        assertThat(entity).isEqualTo(new Entity(EntityType.USER, "u1", null));
    }

    @Test
    void failedLoginOfAnUnknownUserHasNoEntityId() {
        Entity entity = AuditEntityMapper.entityOf(EventTypes.LOGIN_FAILED,
                json("{\"userId\":null,\"username\":\"ghost\",\"reason\":\"BAD_CREDENTIALS\"}"));

        assertThat(entity).isEqualTo(new Entity(EntityType.USER, null, null));
    }

    @Test
    void unknownTypeHasNoEntity() {
        assertThat(AuditEntityMapper.entityOf("customer.created", json("{\"customerId\":\"c1\"}")))
                .isEqualTo(new Entity(null, null, null));
        assertThat(AuditEntityMapper.entityOf(null, json("{}"))).isEqualTo(new Entity(null, null, null));
    }

    @Test
    void objectFieldsAreIgnoredAndLongValuesCut() {
        String longId = "x".repeat(100);

        Entity entity = AuditEntityMapper.entityOf(EventTypes.TRANSACTION_BLOCKED,
                json("{\"transactionId\":\"" + longId + "\",\"modelVersion\":{\"name\":\"m\"}}"));

        assertThat(entity.id()).hasSize(64);
        assertThat(entity.modelVersion()).isNull();
    }

    @Test
    void correlationIdIsParsedOnlyWhenItIsACanonicalUuid() {
        UUID id = UUID.randomUUID();

        assertThat(AuditEntityMapper.correlationId(id.toString())).isEqualTo(id);
        assertThat(AuditEntityMapper.correlationId(id.toString().toUpperCase())).isEqualTo(id);
        assertThat(AuditEntityMapper.correlationId(null)).isNull();
        assertThat(AuditEntityMapper.correlationId(" ")).isNull();
        assertThat(AuditEntityMapper.correlationId("not-a-uuid")).isNull();
        assertThat(AuditEntityMapper.correlationId("1-2-3-4-5")).isNull();
    }

    private static JsonNode json(String text) {
        return JSON.readTree(text);
    }
}
