package com.smr.template.domain.exception;

import com.smr.template.domain.model.CatalogItemId;

/**
 * El identificador asignado al nuevo ítem de catálogo ya está en uso (secuencia desincronizada con
 * los datos existentes). Se traduce a {@code 409 Conflict}; reintentar asigna un identificador nuevo.
 */
public class CatalogItemIdConflictException extends ConcurrencyConflictException {

    public CatalogItemIdConflictException(CatalogItemId catalogItemId) {
        super("catalog-item-id-conflict", "El identificador %d asignado al ítem de catálogo ya está en uso. Intente nuevamente."
                .formatted(catalogItemId.value()));
    }
}
