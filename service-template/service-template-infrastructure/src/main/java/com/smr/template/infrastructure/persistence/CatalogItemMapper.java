package com.smr.template.infrastructure.persistence;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** Mapper MyBatis de la tabla {@code lista}. El SQL vive en {@code mapper/CatalogItemMapper.xml}. */
@Mapper
public interface CatalogItemMapper {

    long nextId();

    CatalogItemRow selectById(@Param("id") int id);

    List<CatalogItemRow> search(@Param("catalogType") String catalogType, @Param("statusCode") Integer statusCode,
            @Param("limit") int limit, @Param("offset") long offset);

    long count(@Param("catalogType") String catalogType, @Param("statusCode") Integer statusCode);

    int insert(CatalogItemRow row);

    /** Actualiza la fila si la versión almacenada es {@code row.version() - 1}. */
    int update(CatalogItemRow row);

    /** Actualiza estado y versión si la versión almacenada es {@code version - 1}. */
    int updateStatus(@Param("id") int id, @Param("statusCode") int statusCode, @Param("version") long version);
}
