package com.smr.template.infrastructure.audit;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.smr.template.infrastructure.audit.AuditPayloadCipher.ProtectedBlock;
import java.util.Map;

/**
 * Mensaje {@code audit-entry.v1} (ADR-026 §3.4) tal como lo produce esta API. El contrato lo define M0
 * {@code audit-monitoring}, su único consumidor, en
 * {@code smr-audit-monitoring/audit-monitoring-api/src/main/resources/asyncapi/audit-monitoring-audit-entries.yaml}; cada
 * API lo produce con su propio DTO, sin librería común. Un cambio de este record se revisa contra ese contrato.
 *
 * <p>En claro solo van ids opacos y datos de la petición. Los valores de los campos cambiados y la IP van en
 * {@code protected}, cifrado con la clave pública de M0 ({@link AuditPayloadCipher}); su contenido descifrado es
 * {@link ProtectedContent}.
 */
public record AuditMessage(
        String auditEntryId,
        String entryType,
        String occurredAt,
        String producer,
        String correlationId,
        String operationId,
        String actorType,
        String actorId,
        String clientId,
        String onBehalfOf,
        String aggregateType,
        String aggregateId,
        Long aggregateVersion,
        String action,
        String auditClass,
        Boolean defaultActive,
        String requestPath,
        String httpMethod,
        Integer httpStatus,
        String outcome,
        Long durationMs,
        Map<String, String> details,
        @JsonProperty("protected") ProtectedBlock protectedBlock) {

    /** Contenido de {@code protected} antes de cifrar. */
    public record ProtectedContent(java.util.List<Change> changes, String sourceIp) {
    }

    /** Campo cambiado con sus valores ya protegidos (secretos fuera, sensibles y cuentas enmascarados). */
    public record Change(String field, Object old, @JsonProperty("new") Object newValue) {
    }
}
