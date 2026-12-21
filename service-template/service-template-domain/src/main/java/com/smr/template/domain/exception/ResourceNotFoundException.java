package com.smr.template.domain.exception;

/**
 * Se lanza cuando el recurso de negocio solicitado no existe. Se traduce a {@code 404 Not Found}.
 */
public class ResourceNotFoundException extends DomainException {

    public ResourceNotFoundException(String message) {
        super(message);
    }

    /** Con código de problema propio (ADR-016), en {@code kebab-case}. */
    protected ResourceNotFoundException(String problemCode, String message) {
        super(problemCode, message);
    }
}
