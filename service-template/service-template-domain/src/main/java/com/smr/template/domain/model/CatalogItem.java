package com.smr.template.domain.model;

import com.smr.template.domain.exception.CatalogItemVersionConflictException;
import com.smr.template.domain.exception.InvalidCatalogItemException;
import com.smr.template.domain.exception.InvalidParentCatalogItemException;
import java.util.Objects;

/**
 * Ítem de un catálogo genérico (país, banco, moneda, etc.). Entidad mutable: sus datos y su estado
 * cambian durante su ciclo de vida, por eso no es un {@code record}.
 *
 * <p>Bloqueo optimista: cada cambio incrementa {@link #version()}. El repositorio persiste el cambio
 * solo si la versión almacenada sigue siendo la anterior ({@code version - 1}).
 */
public final class CatalogItem {

    /** Versión con la que nace todo ítem. */
    public static final long INITIAL_VERSION = 1L;

    private final CatalogItemId id;
    private CatalogItemDetails details;
    private CatalogItemStatus status;
    private long version;

    public CatalogItem(CatalogItemId id, CatalogItemDetails details, CatalogItemStatus status, long version) {
        this.id = require(id, "identificador");
        this.details = checkParent(id, require(details, "datos"));
        this.status = require(status, "estado");
        if (version < INITIAL_VERSION) {
            throw new InvalidCatalogItemException("La versión del ítem de catálogo debe ser mayor que cero.");
        }
        this.version = version;
    }

    /** Crea un ítem nuevo; todo ítem nace activo y en la versión inicial. */
    public static CatalogItem create(CatalogItemId id, CatalogItemDetails details) {
        return new CatalogItem(id, details, CatalogItemStatus.ACTIVE, INITIAL_VERSION);
    }

    /**
     * Copia del estado actual. El servicio la toma antes de modificar el ítem para pasar al repositorio el estado
     * anterior y el nuevo (auditoría de cambios, ADR-026 §3.5.1).
     */
    public CatalogItem snapshot() {
        return new CatalogItem(id, details, status, version);
    }

    /**
     * Reemplaza los datos editables y el estado del ítem.
     *
     * @param expectedVersion versión que el cliente leyó antes de modificar
     * @throws CatalogItemVersionConflictException si el ítem cambió desde esa lectura
     */
    public void update(CatalogItemDetails newDetails, CatalogItemStatus newStatus, long expectedVersion) {
        if (expectedVersion != version) {
            throw new CatalogItemVersionConflictException(id);
        }
        this.details = checkParent(id, require(newDetails, "datos"));
        this.status = require(newStatus, "estado");
        this.version++;
    }

    /**
     * Elimina lógicamente el ítem.
     *
     * @return {@code true} si el ítem estaba activo y cambió de estado
     */
    public boolean deactivate() {
        if (status == CatalogItemStatus.INACTIVE) {
            return false;
        }
        status = CatalogItemStatus.INACTIVE;
        version++;
        return true;
    }

    public CatalogItemId id() {
        return id;
    }

    public CatalogItemDetails details() {
        return details;
    }

    public CatalogItemStatus status() {
        return status;
    }

    public long version() {
        return version;
    }

    private static CatalogItemDetails checkParent(CatalogItemId id, CatalogItemDetails details) {
        if (id.equals(details.parentId())) {
            throw InvalidParentCatalogItemException.selfReference();
        }
        return details;
    }

    private static <T> T require(T value, String fieldName) {
        if (value == null) {
            throw new InvalidCatalogItemException("El campo %s del ítem de catálogo es obligatorio.".formatted(fieldName));
        }
        return value;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CatalogItem item && id.equals(item.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
