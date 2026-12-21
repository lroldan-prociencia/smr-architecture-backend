package com.smr.template.domain.port;

import java.util.Objects;

/**
 * Campo cambiado de un agregado auditado. Los valores pueden ser {@code null} (alta o campo vaciado).
 *
 * @param field nombre del campo en {@code camelCase}, igual al de la fila que se persiste
 * @param oldValue valor anterior
 * @param newValue valor nuevo
 */
public record AuditFieldChange(String field, Object oldValue, Object newValue) {

    public AuditFieldChange {
        Objects.requireNonNull(field, "field");
    }
}
