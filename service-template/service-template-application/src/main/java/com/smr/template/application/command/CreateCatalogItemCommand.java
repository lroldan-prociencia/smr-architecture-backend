package com.smr.template.application.command;

/** Solicitud de registro de un ítem de catálogo. Los campos opcionales admiten {@code null}. */
public record CreateCatalogItemCommand(
        String catalogType,
        String code,
        String description,
        String siafCode,
        Integer sortOrder,
        String tag,
        String concytecCode,
        Integer parentId) {
}
