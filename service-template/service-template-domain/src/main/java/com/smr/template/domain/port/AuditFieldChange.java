package com.smr.template.domain.port;

import java.util.Objects;

/**
 * Campo cambiado de un agregado auditado. Los valores pueden ser {@code null} (alta o campo vaciado).
 *
 * @param field nombre del campo de la fila que se persiste ({@code *Row}, en {@code camelCase}); el adaptador lo
 *     registra como la columna en {@code snake_case}
 * @param oldValue valor anterior
 * @param newValue valor nuevo
 */
public record AuditFieldChange(String field, Object oldValue, Object newValue) {

    public AuditFieldChange {
        Objects.requireNonNull(field, "field");
    }
}
