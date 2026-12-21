package com.smr.template.domain.port;

import com.smr.template.domain.exception.CatalogItemIdConflictException;
import com.smr.template.domain.exception.CatalogItemVersionConflictException;
import com.smr.template.domain.model.CatalogItem;
import com.smr.template.domain.model.CatalogItemCriteria;
import com.smr.template.domain.model.CatalogItemId;
import com.smr.template.domain.model.CatalogItemPage;
import java.util.Optional;

/**
 * Puerto de persistencia de ítems de catálogo. {@code CatalogItem} es un agregado auditado (ADR-026): las
 * escrituras reciben el estado anterior que cargó el servicio y el nuevo, para registrar solo los campos cambiados.
 * El bloqueo optimista garantiza que, si la escritura tiene éxito, el estado anterior es el que había en la base.
 */
public interface CatalogItemRepository {

    /** Reserva un identificador nuevo para un ítem de catálogo. */
    CatalogItemId nextId();

    Optional<CatalogItem> findById(CatalogItemId id);

    CatalogItemPage search(CatalogItemCriteria criteria);

    /** @throws CatalogItemIdConflictException si el identificador ya está en uso */
    void insert(CatalogItem item);

    /**
     * Persiste datos, estado y versión del ítem si la versión almacenada sigue siendo
     * {@code updated.version() - 1}.
     *
     * @param previous estado que cargó el servicio antes de modificarlo
     * @param updated estado nuevo
     * @throws CatalogItemVersionConflictException si otra operación modificó el ítem
     */
    void update(CatalogItem previous, CatalogItem updated);

    /**
     * Persiste solo el estado y la versión del ítem, con la misma verificación de versión que
     * {@link #update(CatalogItem, CatalogItem)}.
     *
     * @param previous estado que cargó el servicio antes de desactivarlo
     * @param updated estado nuevo
     * @throws CatalogItemVersionConflictException si otra operación modificó el ítem
     */
    void updateStatus(CatalogItem previous, CatalogItem updated);
}
