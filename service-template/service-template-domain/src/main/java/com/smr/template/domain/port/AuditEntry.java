package com.smr.template.domain.port;

import java.util.List;
import java.util.Objects;

/**
 * Cambio de un agregado auditado: solo los campos que cambiaron, con la acción de negocio (ADR-026 §3.2).
 *
 * @param aggregateType tipo del agregado, igual al declarado en {@code smr.audit.aggregates} (ej. {@code CatalogItem})
 * @param aggregateId id opaco del agregado
 * @param aggregateVersion versión del agregado después del cambio
 * @param action acción de negocio en inglés y mayúsculas ({@code CREATE}, {@code UPDATE}, {@code DEACTIVATE},
 *     {@code SUBMIT}, {@code APPROVE})
 * @param changes campos cambiados con su valor anterior y nuevo, sin proteger todavía
 */
public record AuditEntry(String aggregateType, String aggregateId, long aggregateVersion, String action,
        List<AuditFieldChange> changes) {

    public AuditEntry {
        Objects.requireNonNull(aggregateType, "aggregateType");
        Objects.requireNonNull(aggregateId, "aggregateId");
        Objects.requireNonNull(action, "action");
        changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
    }

    public boolean hasChanges() {
        return !changes.isEmpty();
    }
}
