package com.smr.template.application.command;

import com.smr.template.domain.model.CatalogItemStatus;

/**
 * Reemplazo completo de los datos editables y del estado de un ítem de catálogo.
 *
 * @param version versión leída por el cliente (bloqueo optimista)
 */
public record UpdateCatalogItemCommand(
        int catalogItemId,
        String catalogType,
        String code,
        String description,
        String siafCode,
        Integer sortOrder,
        String tag,
        String concytecCode,
        Integer parentId,
        CatalogItemStatus status,
        long version) {
}
