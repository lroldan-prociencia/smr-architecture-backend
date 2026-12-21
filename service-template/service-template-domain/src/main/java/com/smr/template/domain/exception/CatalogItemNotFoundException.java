package com.smr.template.domain.exception;

import com.smr.template.domain.model.CatalogItemId;

/** El ítem de catálogo solicitado no existe. Se traduce a {@code 404 Not Found}. */
public class CatalogItemNotFoundException extends ResourceNotFoundException {

    public CatalogItemNotFoundException(CatalogItemId catalogItemId) {
        super("catalog-item-not-found", "No existe el ítem de catálogo con identificador %d.".formatted(catalogItemId.value()));
    }
}
