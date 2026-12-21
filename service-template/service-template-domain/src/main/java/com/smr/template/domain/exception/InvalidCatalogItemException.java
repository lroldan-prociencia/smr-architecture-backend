package com.smr.template.domain.exception;

/** Los datos del ítem de catálogo violan una invariante del dominio. Se traduce a {@code 422}. */
public class InvalidCatalogItemException extends BusinessRuleViolationException {

    public InvalidCatalogItemException(String message) {
        super("invalid-catalog-item", message);
    }
}
