package com.smr.template.domain.model;

import com.smr.template.domain.exception.InvalidCatalogItemException;

/**
 * Datos editables de un ítem de catálogo. Los límites de longitud reflejan las columnas de la tabla
 * {@code lista}; los campos opcionales admiten {@code null}.
 *
 * <p>La descripción es opcional en el dominio porque existen ítems heredados sin ella; el contrato
 * OpenAPI la exige al registrar o actualizar.
 *
 * @param catalogType tipo de catálogo al que pertenece el ítem (obligatorio)
 * @param code código funcional dentro del catálogo
 * @param description descripción visible
 * @param siafCode código equivalente en el SIAF
 * @param sortOrder orden de presentación dentro del catálogo
 * @param tag etiqueta libre de agrupación o búsqueda
 * @param concytecCode código equivalente en CONCYTEC
 * @param parentId ítem de catálogo superior
 */
public record CatalogItemDetails(
        String catalogType,
        String code,
        String description,
        String siafCode,
        Integer sortOrder,
        String tag,
        String concytecCode,
        CatalogItemId parentId) {

    static final int CATALOG_TYPE_MAX_LENGTH = 30;
    static final int CODE_MAX_LENGTH = 30;
    static final int DESCRIPTION_MAX_LENGTH = 300;
    static final int SIAF_CODE_MAX_LENGTH = 10;
    static final int TAG_MAX_LENGTH = 100;
    static final int CONCYTEC_CODE_MAX_LENGTH = 10;

    public CatalogItemDetails {
        requireText(catalogType, "tipo de catálogo", CATALOG_TYPE_MAX_LENGTH);
        checkMaxLength(description, "descripción", DESCRIPTION_MAX_LENGTH);
        checkMaxLength(code, "código", CODE_MAX_LENGTH);
        checkMaxLength(siafCode, "código SIAF", SIAF_CODE_MAX_LENGTH);
        checkMaxLength(tag, "etiqueta", TAG_MAX_LENGTH);
        checkMaxLength(concytecCode, "código CONCYTEC", CONCYTEC_CODE_MAX_LENGTH);
    }

    private static void requireText(String value, String fieldName, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new InvalidCatalogItemException("El campo %s del ítem de catálogo es obligatorio.".formatted(fieldName));
        }
        checkMaxLength(value, fieldName, maxLength);
    }

    private static void checkMaxLength(String value, String fieldName, int maxLength) {
        if (value != null && value.length() > maxLength) {
            throw new InvalidCatalogItemException(
                    "El campo %s del ítem de catálogo admite como máximo %d caracteres.".formatted(fieldName, maxLength));
        }
    }
}
