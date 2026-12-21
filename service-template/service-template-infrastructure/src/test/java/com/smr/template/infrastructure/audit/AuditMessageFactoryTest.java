package com.smr.template.infrastructure.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.smr.template.application.audit.ActorType;
import com.smr.template.application.audit.AuditContext;
import com.smr.template.application.audit.FailedWriteRequest;
import com.smr.template.domain.port.AuditEntry;
import com.smr.template.domain.port.AuditFieldChange;
import com.smr.template.infrastructure.audit.AuditProperties.AggregatePolicy;
import com.smr.template.infrastructure.persistence.OutboxEventRow;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AuditMessageFactoryTest {

    private static final String SOURCE_IP = "203.0.113.25";
    private static final AuditContext CONTEXT = new AuditContext(ActorType.USER, "user-sub", "web-client", null,
            SOURCE_IP, "/v1/persons/7", "PUT", "updatePerson", "corr-1");
    private static final AggregatePolicy PERSON_POLICY = new AggregatePolicy(AuditClass.MANDATORY, true,
            Set.of("passwordHash"), Set.of("disability"), Set.of("accountNumber"));

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final AuditMessageFactory factory = new AuditMessageFactory(
            new AuditProperties("platform-security", "smr.platform-security.audit", "audit-entry.v1",
                    new ByteArrayResource(new byte[0]), "1", Map.of("Person", PERSON_POLICY)),
            new AuditPayloadCipher(AuditTestKeys.KEY_PAIR.getPublic(), "1"));

    private static AuditEntry personChange(AuditFieldChange... changes) {
        return new AuditEntry("Person", "7", 4, "UPDATE", List.of(changes));
    }

    private JsonNode protectedContent(OutboxEventRow row) throws GeneralSecurityException {
        JsonNode payload = jsonMapper.readTree(row.payload());
        AuditPayloadCipher.ProtectedBlock block = jsonMapper.treeToValue(payload.get("protected"),
                AuditPayloadCipher.ProtectedBlock.class);
        return jsonMapper.readTree(AuditTestKeys.decrypt(block, row.eventId()));
    }

    @Test
    void shouldNotWriteChangedValuesInClear() {
        OutboxEventRow row = factory.dataChange(personChange(new AuditFieldChange("lastName", "Quispe", "Mamani")),
                CONTEXT).orElseThrow();

        assertThat(row.payload()).doesNotContain("Quispe", "Mamani", SOURCE_IP);
    }

    @Test
    void shouldCarryChangedValuesInsideProtectedBlock() throws GeneralSecurityException {
        OutboxEventRow row = factory.dataChange(personChange(new AuditFieldChange("lastName", "Quispe", "Mamani")),
                CONTEXT).orElseThrow();

        assertThat(protectedContent(row).get("changes").get(0).get("new").asString()).isEqualTo("Mamani");
    }

    @Test
    void shouldCarrySourceIpInsideProtectedBlock() throws GeneralSecurityException {
        OutboxEventRow row = factory.dataChange(personChange(new AuditFieldChange("lastName", "Quispe", "Mamani")),
                CONTEXT).orElseThrow();

        assertThat(protectedContent(row).get("sourceIp").asString()).isEqualTo(SOURCE_IP);
    }

    @Test
    void shouldNeverRecordSecretFields() throws GeneralSecurityException {
        OutboxEventRow row = factory.dataChange(personChange(new AuditFieldChange("passwordHash", "a", "b"),
                new AuditFieldChange("lastName", "Quispe", "Mamani")), CONTEXT).orElseThrow();

        assertThat(protectedContent(row).get("changes").toString()).doesNotContain("passwordHash");
    }

    @Test
    void shouldSkipEntryWhenOnlySecretFieldsChanged() {
        assertThat(factory.dataChange(personChange(new AuditFieldChange("passwordHash", "a", "b")), CONTEXT)).isEmpty();
    }

    @Test
    void shouldMaskSensitiveFieldValues() throws GeneralSecurityException {
        OutboxEventRow row = factory.dataChange(personChange(new AuditFieldChange("disability", "NONE", "VISUAL")),
                CONTEXT).orElseThrow();

        assertThat(protectedContent(row).get("changes").get(0).get("new").asString()).isEqualTo(AuditMessageFactory.MASK);
    }

    @Test
    void shouldKeepOnlyLastFourCharactersOfAccountNumbers() throws GeneralSecurityException {
        OutboxEventRow row = factory.dataChange(
                personChange(new AuditFieldChange("accountNumber", null, "00219300123456789012")), CONTEXT).orElseThrow();

        assertThat(protectedContent(row).get("changes").get(0).get("new").asString()).isEqualTo("*****9012");
    }

    @Test
    void shouldDeclareAuditClassOfAggregate() {
        OutboxEventRow row = factory.dataChange(personChange(new AuditFieldChange("lastName", "Quispe", "Mamani")),
                CONTEXT).orElseThrow();

        assertThat(jsonMapper.readTree(row.payload()).get("auditClass").asString()).isEqualTo("MANDATORY");
    }

    @Test
    void shouldUseAuditExchangeOfApi() {
        OutboxEventRow row = factory.dataChange(personChange(new AuditFieldChange("lastName", "Quispe", "Mamani")),
                CONTEXT).orElseThrow();

        assertThat(row.exchange()).isEqualTo("smr.platform-security.audit");
    }

    @Test
    void shouldRejectAggregateMissingFromCatalog() {
        AuditEntry entry = new AuditEntry("Contest", "1", 1, "UPDATE", List.of(new AuditFieldChange("name", "a", "b")));

        assertThatThrownBy(() -> factory.dataChange(entry, CONTEXT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldRecordOutcomeOfFailedWrite() {
        UUID auditEntryId = UuidV7.next();
        OutboxEventRow row = factory.failedWrite(
                new FailedWriteRequest(CONTEXT, Instant.now(), 422, 35, "urn:smr:problem:common:business-rule-violation"),
                auditEntryId);

        assertThat(jsonMapper.readTree(row.payload()).get("outcome").asString()).isEqualTo("INVALID");
    }

    @Test
    void shouldUseAuditEntryIdAsOutboxEventIdOfFailedWrite() {
        UUID auditEntryId = UuidV7.next();
        OutboxEventRow row = factory.failedWrite(new FailedWriteRequest(CONTEXT, Instant.now(), 500, 12, null),
                auditEntryId);

        assertThat(row.eventId()).isEqualTo(auditEntryId.toString());
    }
}
