package com.smr.template.domain.model;

import com.smr.template.domain.exception.InvalidCatalogItemException;

/**
 * Criterio de búsqueda paginada de ítems de catálogo.
 *
 * @param catalogType filtra por tipo de catálogo; {@code null} no filtra
 * @param status filtra por estado; {@code null} no filtra
 * @param page número de página, iniciando en 0
 * @param size cantidad de ítems por página
 */
public record CatalogItemCriteria(String catalogType, CatalogItemStatus status, int page, int size) {

    public static final int MAX_PAGE_SIZE = 200;

    public CatalogItemCriteria {
        if (page < 0) {
            throw new InvalidCatalogItemException("El número de página no puede ser negativo.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidCatalogItemException(
                    "El tamaño de página debe estar entre 1 y %d.".formatted(MAX_PAGE_SIZE));
        }
    }

    /** Posición del primer ítem de la página. */
    public long offset() {
        return (long) page * size;
    }
}
