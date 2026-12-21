package com.smr.template.domain.model;

import java.util.List;

/**
 * Página de ítems de catálogo.
 *
 * @param items ítems de la página
 * @param totalElements total de ítems que cumplen el criterio
 */
public record CatalogItemPage(List<CatalogItem> items, long totalElements) {

    public CatalogItemPage {
        items = List.copyOf(items);
    }
}
