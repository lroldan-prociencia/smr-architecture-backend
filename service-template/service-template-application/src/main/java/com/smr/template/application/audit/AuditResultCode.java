package com.smr.template.application.audit;

/**
 * Resultado de una entrada de auditoría (columna {@code result_code} de {@code audit_outbox}, ADR-030; glosario:
 * {@code AuditResultCode}). Distinto de {@link AuditOutcome}, que es el del logger {@code AUDIT}.
 */
public enum AuditResultCode {
    /** Correcto. */
    OK,
    /** Rechazo de negocio o de validación ({@code 4xx}). */
    FAILED,
    /** Credencial o acceso rechazado ({@code 401}, {@code 403}). */
    DENIED,
    /** Falla técnica ({@code 5xx}). */
    ERROR;

    public static AuditResultCode fromHttpStatus(int status) {
        if (status < 400) {
            return OK;
        }
        if (status == 401 || status == 403) {
            return DENIED;
        }
        return status >= 500 ? ERROR : FAILED;
    }
}
