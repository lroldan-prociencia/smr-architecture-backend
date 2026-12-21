package com.smr.template.infrastructure.audit;

import com.smr.template.domain.port.AuditFieldChange;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Compara dos filas persistidas ({@code *Row}, siempre {@code record}) y devuelve solo los campos que cambiaron
 * (ADR-026 §3.5.1). Se comparan las filas y no los objetos de dominio, para auditar lo que realmente se guarda.
 */
public final class RowChanges {

    private RowChanges() {
    }

    /**
     * @param previous fila anterior; {@code null} en un alta
     * @param updated fila nueva
     * @param ignoredFields campos que no se comparan (identificador y {@code version}, que ya viajan aparte)
     */
    public static <R extends Record> List<AuditFieldChange> between(R previous, R updated, Set<String> ignoredFields) {
        Objects.requireNonNull(updated, "updated");
        if (previous != null && previous.getClass() != updated.getClass()) {
            throw new IllegalArgumentException("Las filas a comparar deben ser del mismo tipo.");
        }
        List<AuditFieldChange> changes = new ArrayList<>();
        for (RecordComponent component : updated.getClass().getRecordComponents()) {
            if (ignoredFields.contains(component.getName())) {
                continue;
            }
            Object oldValue = previous == null ? null : read(component, previous);
            Object newValue = read(component, updated);
            if (!Objects.equals(oldValue, newValue)) {
                changes.add(new AuditFieldChange(component.getName(), oldValue, newValue));
            }
        }
        return changes;
    }

    private static Object read(RecordComponent component, Record row) {
        try {
            return component.getAccessor().invoke(row);
        } catch (IllegalAccessException | InvocationTargetException exception) {
            throw new IllegalStateException("No se pudo leer el campo " + component.getName(), exception);
        }
    }
}
