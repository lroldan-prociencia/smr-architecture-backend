package com.smr.template.domain.exception;

import com.smr.template.domain.model.CatalogItemId;

/**
 * El ítem de catálogo fue modificado por otra operación después de que el cliente lo leyó (bloqueo
 * optimista). Se traduce a {@code 409 Conflict}.
 */
public class CatalogItemVersionConflictException extends ConcurrencyConflictException {

    public CatalogItemVersionConflictException(CatalogItemId catalogItemId) {
        super("El ítem de catálogo %d fue modificado por otra operación. Consulte su versión vigente e intente nuevamente."
                .formatted(catalogItemId.value()));
    }
}
