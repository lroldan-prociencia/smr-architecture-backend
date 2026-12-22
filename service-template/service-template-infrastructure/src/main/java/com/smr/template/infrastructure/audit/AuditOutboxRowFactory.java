package com.smr.template.infrastructure.audit;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.smr.template.application.audit.AuditContext;
import com.smr.template.application.audit.AuditResultCode;
import com.smr.template.application.audit.FailedWriteRequest;
import com.smr.template.domain.port.AuditEntry;
import com.smr.template.domain.port.AuditFieldChange;
import com.smr.template.infrastructure.audit.AuditProperties.AggregatePolicy;
import com.smr.template.infrastructure.persistence.AuditOutboxRow;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Arma la fila de {@code audit_outbox} (ADR-030), que es el mensaje {@code audit-entry.v1} 2.0.0 (ADR-026 §3.4):
 * aplica la protección del catálogo y pasa los campos cambiados a {@code JSON}. No escribe en la base ni cifra: la
 * auditoría nunca protege un dato menos que su tabla, y lo que la tabla guarda en claro va en claro.
 *
 * <p>El contrato lo define M0 en
 * {@code smr-audit-monitoring/audit-monitoring-api/src/main/resources/asyncapi/audit-monitoring-audit-entries.yaml}; un
 * cambio aquí se revisa contra él.
 */
@Component
public class AuditOutboxRowFactory {

    static final String DATA_CHANGE = "DATA_CHANGE";
    static final String WRITE_REQUEST = "WRITE_REQUEST";
    /** Valor de los campos cifrados en su tabla ({@code *_enc}) y de los sensibles (ADR-026 §3.4). */
    static final String CHANGED = "changed";
    static final String MASK = "*****";
    static final String ENCRYPTED_SUFFIX = "_enc";
    static final String HASH_SUFFIX = "_hash";
    static final int ERROR_CODE_MAX_LENGTH = 50;
    private static final int VISIBLE_DIGITS = 4;

    private final AuditProperties properties;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public AuditOutboxRowFactory(AuditProperties properties) {
        this.properties = properties;
    }

    /**
     * Fila de un {@code DATA_CHANGE}.
     *
     * @return vacío si, después de quitar los secretos, no queda ningún campo cambiado
     * @throws IllegalStateException si el agregado no está en el catálogo
     */
    public Optional<AuditOutboxRow> dataChange(AuditEntry entry, AuditContext context) {
        AggregatePolicy policy = properties.policyOf(entry.aggregateType());
        List<Change> changes = protect(entry.changes(), policy);
        if (changes.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new AuditOutboxRow(UuidV7.next().toString(), utc(Instant.now()), DATA_CHANGE,
                properties.sourceApi(), context.actorId(), context.sourceIp(), context.correlationId(),
                context.httpMethod(), context.route(), null, null, AuditResultCode.OK.name(), entry.aggregateType(),
                entry.aggregatePublicId(), entry.action(), entry.versionFrom(), entry.versionTo(),
                jsonMapper.writeValueAsString(changes), null, jsonMapper.writeValueAsString(details(context, null))));
    }

    /** Fila de un {@code WRITE_REQUEST}, con el id que también usa el respaldo del logger {@code AUDIT}. */
    public AuditOutboxRow failedWrite(FailedWriteRequest request, UUID eventId) {
        AuditContext context = request.context();
        return new AuditOutboxRow(eventId.toString(), utc(request.occurredAt()), WRITE_REQUEST, properties.sourceApi(),
                context.actorId(), context.sourceIp(), context.correlationId(), context.httpMethod(), context.route(),
                request.httpStatus(), request.durationMs(), request.resultCode().name(), null, null, null, null, null,
                null, errorCode(request.problemType()),
                jsonMapper.writeValueAsString(details(context, request.problemType())));
    }

    /** Quita los secretos y protege los valores; el nombre del campo pasa a la columna ({@code snake_case}). */
    static List<Change> protect(List<AuditFieldChange> changes, AggregatePolicy policy) {
        List<Change> protectedChanges = new ArrayList<>();
        for (AuditFieldChange change : changes) {
            String column = toColumnName(change.field());
            if (policy.secretFields().contains(column)
                    || column.endsWith(HASH_SUFFIX) && !policy.hashFields().contains(column)) {
                continue;
            }
            if (policy.maskedFields().contains(column) || column.endsWith(ENCRYPTED_SUFFIX)) {
                protectedChanges.add(new Change(column, changed(change.oldValue()), changed(change.newValue())));
            } else if (policy.lastFourFields().contains(column)) {
                protectedChanges.add(new Change(column, lastFour(change.oldValue()), lastFour(change.newValue())));
            } else {
                protectedChanges.add(new Change(column, change.oldValue(), change.newValue()));
            }
        }
        return protectedChanges;
    }

    /** {@code camelCase} del componente de la fila → {@code snake_case} de la columna ({@code nameEn} → {@code name_en}). */
    static String toColumnName(String field) {
        StringBuilder column = new StringBuilder(field.length() + 4);
        for (int i = 0; i < field.length(); i++) {
            char character = field.charAt(i);
            if (Character.isUpperCase(character)) {
                if (i > 0) {
                    column.append('_');
                }
                column.append(Character.toLowerCase(character));
            } else {
                column.append(character);
            }
        }
        return column.toString();
    }

    /** Claves de {@code details} en {@code snake_case}; solo las que tienen valor. */
    private static Map<String, String> details(AuditContext context, String problemType) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("actor_type", context.actorType().name());
        putIfPresent(details, "operation_id", context.operationId());
        putIfPresent(details, "client_id", context.clientId());
        putIfPresent(details, "on_behalf_of", context.onBehalfOf());
        putIfPresent(details, "problem_type", problemType);
        return details;
    }

    private static void putIfPresent(Map<String, String> details, String key, String value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    /** Código del problema (ADR-016): lo que sigue al último {@code :} del URN. */
    static String errorCode(String problemType) {
        if (problemType == null) {
            return null;
        }
        String code = problemType.substring(problemType.lastIndexOf(':') + 1);
        return code.length() <= ERROR_CODE_MAX_LENGTH ? code : code.substring(0, ERROR_CODE_MAX_LENGTH);
    }

    private static String changed(Object value) {
        return value == null ? null : CHANGED;
    }

    private static String lastFour(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString();
        return text.length() <= VISIBLE_DIGITS ? MASK : MASK + text.substring(text.length() - VISIBLE_DIGITS);
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    /** Elemento de {@code changes}: columna con sus valores ya protegidos. */
    record Change(String field, Object old, @JsonProperty("new") Object newValue) {
    }
}
