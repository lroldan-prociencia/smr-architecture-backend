package com.smr.template.domain.exception;

/**
 * Se lanza cuando un {@code UPDATE} con bloqueo optimista no afecta filas porque la versión del
 * agregado cambió. Se traduce a {@code 409 Conflict}.
 */
public class ConcurrencyConflictException extends DomainException {

    public ConcurrencyConflictException(String message) {
        super(message);
    }

    /** Con código de problema propio (ADR-016), en {@code kebab-case}. */
    protected ConcurrencyConflictException(String problemCode, String message) {
        super(problemCode, message);
    }
}
