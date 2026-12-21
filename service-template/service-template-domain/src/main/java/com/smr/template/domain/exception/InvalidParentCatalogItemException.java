package com.smr.template.domain.exception;

import com.smr.template.domain.model.CatalogItemId;

/**
 * El ítem de catálogo superior indicado no es válido: no existe, es el mismo ítem o formaría un
 * ciclo en la jerarquía. Se traduce a {@code 422}.
 */
public class InvalidParentCatalogItemException extends BusinessRuleViolationException {

    private InvalidParentCatalogItemException(String message) {
        super("invalid-parent-catalog-item", message);
    }

    public static InvalidParentCatalogItemException notFound(CatalogItemId parentId) {
        return new InvalidParentCatalogItemException(
                "No existe el ítem de catálogo superior con identificador %d.".formatted(parentId.value()));
    }

    public static InvalidParentCatalogItemException selfReference() {
        return new InvalidParentCatalogItemException("Un ítem de catálogo no puede ser su propio ítem superior.");
    }

    public static InvalidParentCatalogItemException cycle() {
        return new InvalidParentCatalogItemException(
                "El ítem de catálogo superior indicado es descendiente del ítem y formaría un ciclo en la jerarquía.");
    }
}
