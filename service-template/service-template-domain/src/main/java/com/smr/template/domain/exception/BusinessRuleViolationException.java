package com.smr.template.domain.exception;

/**
 * Se lanza cuando una invariante o regla de negocio es violada. Se traduce a
 * {@code 422 Unprocessable Content}.
 */
public class BusinessRuleViolationException extends DomainException {

    public BusinessRuleViolationException(String message) {
        super(message);
    }

    /** Con código de problema propio (ADR-016), en {@code kebab-case}. */
    protected BusinessRuleViolationException(String problemCode, String message) {
        super(problemCode, message);
    }
}
