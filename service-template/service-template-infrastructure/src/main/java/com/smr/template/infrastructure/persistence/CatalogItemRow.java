package com.smr.template.infrastructure.persistence;

/**
 * Fila de la tabla heredada {@code lista}. La columna {@code embedding_descripcion} no se lee ni se
 * escribe desde este servicio.
 *
 * @param id {@code id_lista}
 * @param catalogType {@code entidad}
 * @param code {@code cod_lista}
 * @param description {@code desc_lista}
 * @param statusCode {@code estado_lista}: {@code 1} activo, {@code 0} inactivo
 * @param siafCode {@code cod_siaf}
 * @param sortOrder {@code orden_lista}
 * @param tag {@code tag_lista}
 * @param concytecCode {@code cod_concytec}
 * @param parentId {@code id_lista_sup}; los datos heredados usan {@code 0} como "sin superior"
 * @param version {@code version} (bloqueo optimista)
 */
public record CatalogItemRow(
        Integer id,
        String catalogType,
        String code,
        String description,
        Integer statusCode,
        String siafCode,
        Integer sortOrder,
        String tag,
        String concytecCode,
        Integer parentId,
        Long version) {
}
