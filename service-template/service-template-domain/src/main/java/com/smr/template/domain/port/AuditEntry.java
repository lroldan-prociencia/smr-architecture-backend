package com.smr.template.domain.port;

import java.util.List;
import java.util.Objects;

/**
 * Cambio de un agregado auditado: solo los campos que cambiaron, con la acción de negocio (ADR-026 §3.2). Es una
 * fila {@code DATA_CHANGE} de {@code audit_outbox} (ADR-030).
 *
 * @param aggregateType tipo del agregado en {@code PascalCase}, como en el glosario y en
 *     {@code ssg_audit.audit_policies} (ej. {@code CatalogItem})
 * @param aggregatePublicId {@code public_id} del registro (el único id que sale del servicio, ADR-030)
 * @param versionFrom {@code row_version} antes del cambio; {@code null} en un alta
 * @param versionTo {@code row_version} después del cambio; {@code null} en una baja física
 * @param action acción de negocio en inglés y mayúsculas ({@code CREATE}, {@code UPDATE}, {@code DEACTIVATE},
 *     {@code SUBMIT}, {@code APPROVE})
 * @param changes campos cambiados con su valor anterior y nuevo, sin proteger todavía
 */
public record AuditEntry(String aggregateType, String aggregatePublicId, Long versionFrom, Long versionTo,
        String action, List<AuditFieldChange> changes) {

    public AuditEntry {
        Objects.requireNonNull(aggregateType, "aggregateType");
        Objects.requireNonNull(aggregatePublicId, "aggregatePublicId");
        Objects.requireNonNull(action, "action");
        changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
    }

    public boolean hasChanges() {
        return !changes.isEmpty();
    }
}
