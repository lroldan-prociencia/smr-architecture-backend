package com.smr.template.infrastructure.audit;

import com.smr.template.application.audit.AuditContext;
import com.smr.template.application.audit.FailedWriteRequest;
import com.smr.template.domain.port.AuditEntry;
import com.smr.template.domain.port.AuditFieldChange;
import com.smr.template.infrastructure.audit.AuditMessage.Change;
import com.smr.template.infrastructure.audit.AuditMessage.ProtectedContent;
import com.smr.template.infrastructure.audit.AuditProperties.AggregatePolicy;
import com.smr.template.infrastructure.persistence.OutboxEventRow;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Arma la fila de {@code outbox_events} con el mensaje {@code audit-entry.v1} (ADR-026 §3.4): aplica la protección
 * del catálogo, cifra {@code protected} y serializa. No escribe en la base.
 */
@Component
public class AuditMessageFactory {

    static final String DATA_CHANGE = "DATA_CHANGE";
    static final String WRITE_REQUEST = "WRITE_REQUEST";
    static final String MASK = "*****";
    private static final String WRITE_REQUEST_AGGREGATE = "WriteRequest";
    private static final int VISIBLE_DIGITS = 4;

    private final AuditProperties properties;
    private final AuditPayloadCipher cipher;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Autowired
    public AuditMessageFactory(AuditProperties properties) {
        this(properties, AuditPayloadCipher.fromPem(properties.publicKeyLocation(), properties.keyVersion()));
    }

    AuditMessageFactory(AuditProperties properties, AuditPayloadCipher cipher) {
        this.properties = properties;
        this.cipher = cipher;
    }

    /**
     * Fila de un {@code DATA_CHANGE}.
     *
     * @return vacío si, después de quitar los secretos, no queda ningún campo cambiado
     * @throws IllegalStateException si el agregado no está en el catálogo
     */
    public Optional<OutboxEventRow> dataChange(AuditEntry entry, AuditContext context) {
        AggregatePolicy policy = properties.policyOf(entry.aggregateType());
        List<Change> changes = protect(entry.changes(), policy);
        if (changes.isEmpty()) {
            return Optional.empty();
        }
        UUID auditEntryId = UuidV7.next();
        Instant occurredAt = Instant.now();
        AuditMessage message = new AuditMessage(auditEntryId.toString(), DATA_CHANGE, occurredAt.toString(),
                properties.producer(), context.correlationId(), context.operationId(), context.actorType().name(),
                context.actorId(), context.clientId(), context.onBehalfOf(), entry.aggregateType(), entry.aggregateId(),
                entry.aggregateVersion(), entry.action(), policy.auditClass().name(), policy.defaultActive(),
                context.requestPath(), context.httpMethod(), null, null, null, null,
                encrypt(auditEntryId, new ProtectedContent(changes, context.sourceIp())));
        return Optional.of(row(auditEntryId, entry.aggregateType(), entry.aggregateId(), message, occurredAt,
                context.correlationId()));
    }

    /** Fila de un {@code WRITE_REQUEST}, con el id que también usa el respaldo del logger {@code AUDIT}. */
    public OutboxEventRow failedWrite(FailedWriteRequest request, UUID auditEntryId) {
        AuditContext context = request.context();
        Map<String, String> details = request.problemType() == null ? null : Map.of("problemType", request.problemType());
        AuditMessage message = new AuditMessage(auditEntryId.toString(), WRITE_REQUEST,
                request.occurredAt().toString(), properties.producer(), context.correlationId(), context.operationId(),
                context.actorType().name(), context.actorId(), context.clientId(), context.onBehalfOf(), null, null,
                null, null, null, null, context.requestPath(), context.httpMethod(), request.httpStatus(),
                request.outcome().name(), request.durationMs(), details,
                encrypt(auditEntryId, new ProtectedContent(List.of(), context.sourceIp())));
        return row(auditEntryId, WRITE_REQUEST_AGGREGATE, auditEntryId.toString(), message, request.occurredAt(),
                context.correlationId());
    }

    static List<Change> protect(List<AuditFieldChange> changes, AggregatePolicy policy) {
        List<Change> protectedChanges = new ArrayList<>();
        for (AuditFieldChange change : changes) {
            String field = change.field();
            if (policy.secretFields().contains(field)) {
                continue;
            }
            if (policy.maskedFields().contains(field)) {
                protectedChanges.add(new Change(field, mask(change.oldValue()), mask(change.newValue())));
            } else if (policy.lastFourFields().contains(field)) {
                protectedChanges.add(new Change(field, lastFour(change.oldValue()), lastFour(change.newValue())));
            } else {
                protectedChanges.add(new Change(field, change.oldValue(), change.newValue()));
            }
        }
        return protectedChanges;
    }

    private static String mask(Object value) {
        return value == null ? null : MASK;
    }

    private static String lastFour(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString();
        return text.length() <= VISIBLE_DIGITS ? MASK : MASK + text.substring(text.length() - VISIBLE_DIGITS);
    }

    private AuditPayloadCipher.ProtectedBlock encrypt(UUID auditEntryId, ProtectedContent content) {
        return cipher.encrypt(jsonMapper.writeValueAsBytes(content), auditEntryId.toString());
    }

    private OutboxEventRow row(UUID auditEntryId, String aggregateType, String aggregateId, AuditMessage message,
            Instant occurredAt, String correlationId) {
        String headers = correlationId == null ? null : jsonMapper.writeValueAsString(Map.of("correlation_id", correlationId));
        return new OutboxEventRow(auditEntryId.toString(), aggregateType, aggregateId, properties.exchange(),
                properties.routingKey(), jsonMapper.writeValueAsString(message), headers,
                OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC));
    }
}
