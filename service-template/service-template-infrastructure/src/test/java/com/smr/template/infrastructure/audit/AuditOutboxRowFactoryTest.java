package com.smr.template.infrastructure.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smr.template.application.audit.ActorType;
import com.smr.template.application.audit.AuditContext;
import com.smr.template.application.audit.FailedWriteRequest;
import com.smr.template.domain.port.AuditEntry;
import com.smr.template.domain.port.AuditFieldChange;
import com.smr.template.infrastructure.audit.AuditProperties.AggregatePolicy;
import com.smr.template.infrastructure.persistence.AuditOutboxRow;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AuditOutboxRowFactoryTest {

    private static final String PERSON_ID = "0f8e7d6c-5b4a-4392-8170-6f5e4d3c2b1a";
    private static final String SOURCE_IP = "203.0.113.25";
    private static final AuditContext CONTEXT = new AuditContext(ActorType.USER, "user-sub", "web-client", null,
            SOURCE_IP, "/v1/persons/{personId}", "PUT", "updatePerson", "corr-1");
    private static final AggregatePolicy PERSON_POLICY = new AggregatePolicy(Set.of("password_hash_value"),
            Set.of("disability"), Set.of("account_number"), Set.of("email_hash"));

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final AuditOutboxRowFactory factory = new AuditOutboxRowFactory(
            new AuditProperties("M01", "smr.platform-security.audit", "audit-entry.v1", Map.of("Person", PERSON_POLICY)));

    private static AuditEntry personChange(AuditFieldChange... changes) {
        return new AuditEntry("Person", PERSON_ID, 3L, 4L, "UPDATE", List.of(changes));
    }

    private AuditOutboxRow lastNameChange() {
        return factory.dataChange(personChange(new AuditFieldChange("lastName", "Quispe", "Mamani")), CONTEXT)
                .orElseThrow();
    }

    private JsonNode firstChange(AuditOutboxRow row) {
        return jsonMapper.readTree(row.changes()).get(0);
    }

    private static UUID eventId() {
        return UuidV7.next();
    }

    @Test
    void shouldRecordChangedValuesInClear() {
        assertThat(firstChange(lastNameChange()).get("new").asString()).isEqualTo("Mamani");
    }

    @Test
    void shouldNameChangedFieldAsColumn() {
        assertThat(firstChange(lastNameChange()).get("field").asString()).isEqualTo("last_name");
    }

    @Test
    void shouldRecordSourceIpInClear() {
        assertThat(lastNameChange().clientIp()).isEqualTo(SOURCE_IP);
    }

    @Test
    void shouldRecordRouteTemplate() {
        assertThat(lastNameChange().route()).isEqualTo("/v1/persons/{personId}");
    }

    @Test
    void shouldTakeActorFromContext() {
        assertThat(lastNameChange().actor()).isEqualTo("user-sub");
    }

    @Test
    void shouldRecordSourceApiCode() {
        assertThat(lastNameChange().sourceApi()).isEqualTo("M01");
    }

    @Test
    void shouldRecordVersionBeforeChange() {
        assertThat(lastNameChange().versionFrom()).isEqualTo(3L);
    }

    @Test
    void shouldRecordDataChangeAsOk() {
        assertThat(lastNameChange().resultCode()).isEqualTo("OK");
    }

    @Test
    void shouldPutActorTypeInDetails() {
        assertThat(jsonMapper.readTree(lastNameChange().details()).get("actor_type").asString()).isEqualTo("USER");
    }

    @Test
    void shouldPutOperationIdInDetails() {
        assertThat(jsonMapper.readTree(lastNameChange().details()).get("operation_id").asString())
                .isEqualTo("updatePerson");
    }

    @Test
    void shouldLeaveOutDetailsWithoutValue() {
        assertThat(jsonMapper.readTree(lastNameChange().details()).has("on_behalf_of")).isFalse();
    }

    @Test
    void shouldNeverRecordSecretFields() {
        AuditOutboxRow row = factory.dataChange(personChange(new AuditFieldChange("passwordHashValue", "a", "b"),
                new AuditFieldChange("lastName", "Quispe", "Mamani")), CONTEXT).orElseThrow();

        assertThat(row.changes()).doesNotContain("password_hash_value");
    }

    @Test
    void shouldNotRecordHashColumnsMissingFromPolicy() {
        AuditOutboxRow row = factory.dataChange(personChange(new AuditFieldChange("documentHash", "a", "b"),
                new AuditFieldChange("lastName", "Quispe", "Mamani")), CONTEXT).orElseThrow();

        assertThat(row.changes()).doesNotContain("document_hash");
    }

    @Test
    void shouldRecordHashColumnsDeclaredInPolicy() {
        AuditOutboxRow row = factory.dataChange(personChange(new AuditFieldChange("emailHash", "h1", "h2")), CONTEXT)
                .orElseThrow();

        assertThat(firstChange(row).get("new").asString()).isEqualTo("h2");
    }

    @Test
    void shouldSkipEntryWhenOnlySecretFieldsChanged() {
        assertThat(factory.dataChange(personChange(new AuditFieldChange("passwordHashValue", "a", "b")), CONTEXT))
                .isEmpty();
    }

    @Test
    void shouldRecordEncryptedColumnsAsChanged() {
        AuditOutboxRow row = factory.dataChange(personChange(new AuditFieldChange("documentNumberEnc", "x1", "x2")),
                CONTEXT).orElseThrow();

        assertThat(firstChange(row).get("new").asString()).isEqualTo(AuditOutboxRowFactory.CHANGED);
    }

    @Test
    void shouldRecordSensitiveFieldsAsChanged() {
        AuditOutboxRow row = factory.dataChange(personChange(new AuditFieldChange("disability", "NONE", "VISUAL")),
                CONTEXT).orElseThrow();

        assertThat(firstChange(row).get("old").asString()).isEqualTo(AuditOutboxRowFactory.CHANGED);
    }

    @Test
    void shouldKeepNullOldValueOfProtectedField() {
        AuditOutboxRow row = factory.dataChange(personChange(new AuditFieldChange("disability", null, "VISUAL")),
                CONTEXT).orElseThrow();

        assertThat(firstChange(row).get("old").isNull()).isTrue();
    }

    @Test
    void shouldKeepOnlyLastFourCharactersOfAccountNumbers() {
        AuditOutboxRow row = factory.dataChange(
                personChange(new AuditFieldChange("accountNumber", null, "00219300123456789012")), CONTEXT).orElseThrow();

        assertThat(firstChange(row).get("new").asString()).isEqualTo("*****9012");
    }

    @Test
    void shouldRejectAggregateMissingFromCatalog() {
        AuditEntry entry = new AuditEntry("Contest", PERSON_ID, 1L, 2L, "UPDATE",
                List.of(new AuditFieldChange("name", "a", "b")));

        assertThatThrownBy(() -> factory.dataChange(entry, CONTEXT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldRecordBusinessRejectionOfFailedWriteAsFailed() {
        AuditOutboxRow row = factory.failedWrite(
                new FailedWriteRequest(CONTEXT, Instant.now(), 422, 35, "urn:smr:problem:common:business-rule-violation"),
                eventId());

        assertThat(row.resultCode()).isEqualTo("FAILED");
    }

    @Test
    void shouldRecordServerErrorOfFailedWriteAsError() {
        AuditOutboxRow row = factory.failedWrite(new FailedWriteRequest(CONTEXT, Instant.now(), 503, 12, null),
                eventId());

        assertThat(row.resultCode()).isEqualTo("ERROR");
    }

    @Test
    void shouldTakeErrorCodeFromProblemType() {
        AuditOutboxRow row = factory.failedWrite(
                new FailedWriteRequest(CONTEXT, Instant.now(), 422, 35, "urn:smr:problem:common:business-rule-violation"),
                eventId());

        assertThat(row.errorCode()).isEqualTo("business-rule-violation");
    }

    @Test
    void shouldPutProblemTypeInDetailsOfFailedWrite() {
        AuditOutboxRow row = factory.failedWrite(
                new FailedWriteRequest(CONTEXT, Instant.now(), 409, 35, "urn:smr:problem:common:concurrency-conflict"),
                eventId());

        assertThat(jsonMapper.readTree(row.details()).get("problem_type").asString())
                .isEqualTo("urn:smr:problem:common:concurrency-conflict");
    }

    @Test
    void shouldUseGivenEventIdForFailedWrite() {
        UUID eventId = eventId();
        AuditOutboxRow row = factory.failedWrite(new FailedWriteRequest(CONTEXT, Instant.now(), 500, 12, null),
                eventId);

        assertThat(row.eventId()).isEqualTo(eventId.toString());
    }

    @Test
    void shouldConvertCamelCaseFieldToSnakeCaseColumn() {
        assertThat(AuditOutboxRowFactory.toColumnName("documentNumberEnc")).isEqualTo("document_number_enc");
    }
}
