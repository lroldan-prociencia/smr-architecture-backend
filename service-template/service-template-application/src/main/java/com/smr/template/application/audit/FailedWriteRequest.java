package com.smr.template.application.audit;

import java.time.Instant;
import java.util.Objects;

/**
 * Petición de escritura que falló ({@code WRITE_REQUEST}, ADR-026 §3.5.2): {@code 4xx} salvo {@code 401} y
 * {@code 403}, o {@code 5xx}. Nunca lleva cuerpos, parámetros de consulta ni cabeceras.
 *
 * @param context contexto de la petición
 * @param occurredAt cuándo llegó la petición
 * @param httpStatus estado HTTP de la respuesta
 * @param durationMs duración en milisegundos
 * @param problemType {@code type} del {@code ProblemDetail} (URN sin datos personales), si lo hubo
 */
public record FailedWriteRequest(AuditContext context, Instant occurredAt, int httpStatus, long durationMs,
        String problemType) {

    public FailedWriteRequest {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    public AuditOutcome outcome() {
        return AuditOutcome.fromHttpStatus(httpStatus);
    }
}
