package com.smr.template.application.query;

import com.smr.template.domain.model.CatalogItemStatus;

/** Consulta paginada de ítems de catálogo; {@code catalogType} y {@code status} son filtros opcionales. */
public record ListCatalogItemsQuery(String catalogType, CatalogItemStatus status, int page, int size) {
}
