package com.smr.template.application.service;

import com.smr.template.application.command.CreateCatalogItemCommand;
import com.smr.template.application.command.DeactivateCatalogItemCommand;
import com.smr.template.application.command.UpdateCatalogItemCommand;
import com.smr.template.application.query.GetCatalogItemQuery;
import com.smr.template.application.query.ListCatalogItemsQuery;
import com.smr.template.domain.exception.CatalogItemNotFoundException;
import com.smr.template.domain.exception.InvalidParentCatalogItemException;
import com.smr.template.domain.model.CatalogItem;
import com.smr.template.domain.model.CatalogItemCriteria;
import com.smr.template.domain.model.CatalogItemDetails;
import com.smr.template.domain.model.CatalogItemId;
import com.smr.template.domain.model.CatalogItemPage;
import com.smr.template.domain.port.CatalogItemRepository;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Casos de uso del catálogo genérico: listar, consultar, registrar, actualizar y desactivar ítems.
 * Clase plana registrada como {@code @Bean} en {@code UseCaseConfig}.
 */
@Slf4j
@RequiredArgsConstructor
public class CatalogItemService {

    private final CatalogItemRepository catalogItemRepository;

    public CatalogItemPage listCatalogItems(ListCatalogItemsQuery query) {
        return catalogItemRepository.search(
                new CatalogItemCriteria(query.catalogType(), query.status(), query.page(), query.size()));
    }

    public CatalogItem getCatalogItem(GetCatalogItemQuery query) {
        return load(new CatalogItemId(query.catalogItemId()));
    }

    public CatalogItem createCatalogItem(CreateCatalogItemCommand command) {
        CatalogItemDetails details = new CatalogItemDetails(command.catalogType(), command.code(),
                command.description(), command.siafCode(), command.sortOrder(), command.tag(),
                command.concytecCode(), toId(command.parentId()));
        checkParentExists(details.parentId());

        CatalogItem item = CatalogItem.create(catalogItemRepository.nextId(), details);
        catalogItemRepository.insert(item);
        log.info("Ítem de catálogo registrado: catalogItemId={}", item.id().value());
        return item;
    }

    public CatalogItem updateCatalogItem(UpdateCatalogItemCommand command) {
        CatalogItem item = load(new CatalogItemId(command.catalogItemId()));
        CatalogItem previous = item.snapshot();
        CatalogItemDetails details = new CatalogItemDetails(command.catalogType(), command.code(),
                command.description(), command.siafCode(), command.sortOrder(), command.tag(),
                command.concytecCode(), toId(command.parentId()));
        item.update(details, command.status(), command.version());
        checkParentHierarchy(item.id(), details.parentId());

        catalogItemRepository.update(previous, item);
        log.info("Ítem de catálogo actualizado: catalogItemId={}, version={}", item.id().value(), item.version());
        return item;
    }

    public void deactivateCatalogItem(DeactivateCatalogItemCommand command) {
        CatalogItem item = load(new CatalogItemId(command.catalogItemId()));
        CatalogItem previous = item.snapshot();
        if (item.deactivate()) {
            catalogItemRepository.updateStatus(previous, item);
            log.info("Ítem de catálogo desactivado: catalogItemId={}", item.id().value());
        }
    }

    private CatalogItem load(CatalogItemId id) {
        return catalogItemRepository.findById(id).orElseThrow(() -> new CatalogItemNotFoundException(id));
    }

    private void checkParentExists(CatalogItemId parentId) {
        if (parentId != null && catalogItemRepository.findById(parentId).isEmpty()) {
            throw InvalidParentCatalogItemException.notFound(parentId);
        }
    }

    /**
     * Verifica que el ítem superior exista y que no sea descendiente del ítem actualizado. Recorre los
     * ancestros hasta la raíz; el conjunto de visitados evita bucles si los datos heredados ya contienen
     * un ciclo que no involucra al ítem.
     */
    private void checkParentHierarchy(CatalogItemId itemId, CatalogItemId parentId) {
        checkParentExists(parentId);
        Set<CatalogItemId> visited = new HashSet<>();
        CatalogItemId current = parentId;
        while (current != null && visited.add(current)) {
            if (current.equals(itemId)) {
                throw InvalidParentCatalogItemException.cycle();
            }
            current = catalogItemRepository.findById(current)
                    .map(ancestor -> ancestor.details().parentId())
                    .orElse(null);
        }
    }

    private static CatalogItemId toId(Integer value) {
        return Optional.ofNullable(value).map(CatalogItemId::new).orElse(null);
    }
}
