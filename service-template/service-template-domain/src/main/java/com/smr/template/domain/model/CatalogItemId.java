package com.smr.template.domain.model;

import com.smr.template.domain.exception.InvalidCatalogItemException;

/** Identificador de un ítem de catálogo. */
public record CatalogItemId(int value) {

    public CatalogItemId {
        if (value < 1) {
            throw new InvalidCatalogItemException("El identificador del ítem de catálogo debe ser mayor que cero.");
        }
    }
}
