package com.smr.template.application.audit;

/** Resultado de una petición auditada (columna {@code outcome} de {@code audit_entries}, ADR-026 §3.2). */
public enum AuditOutcome {
    SUCCESS, DENIED, NOT_FOUND, INVALID, CONFLICT, ERROR;

    public static AuditOutcome fromHttpStatus(int status) {
        if (status < 400) {
            return SUCCESS;
        }
        return switch (status) {
            case 401, 403 -> DENIED;
            case 404 -> NOT_FOUND;
            case 409 -> CONFLICT;
            default -> status >= 500 ? ERROR : INVALID;
        };
    }
}
