package com.smr.template.infrastructure.persistence;

import java.time.OffsetDateTime;

/**
 * Fila nueva de {@code audit_outbox} (ADR-030; la tabla la crea el DBA con {@code util.pr_create_audit_outbox}).
 * Es el mensaje {@code audit-entry.v1} 2.0.0 que el relay publica a M0 (ADR-026 §3.4).
 *
 * <p>Lo que no está aquí lo llena la base: {@code entity_id}, {@code actor_role}, {@code db_user} y
 * {@code trace_id} desde {@code util.set_context}, y las columnas de control del outbox ({@code status},
 * {@code attempts}, {@code next_attempt_at}) con su valor por defecto. {@code actor}, {@code client_ip} y
 * {@code correlation_id} se envían desde {@code AuditContext}, porque el {@code WRITE_REQUEST} se guarda en otro hilo
 * y otra transacción.
 *
 * @param eventId id del mensaje (UUID v7); M0 evita duplicados con él
 * @param occurredAt cuándo ocurrió
 * @param entryType {@code DATA_CHANGE} o {@code WRITE_REQUEST}
 * @param sourceApi código de la API ({@code smr.audit.source-api})
 * @param actor id opaco del actor ({@code sub}, {@code client_id} o nombre de la tarea)
 * @param clientIp IP de origen, o {@code null}
 * @param correlationId {@code X-Correlation-Id}, o {@code null}
 * @param httpMethod método HTTP, o {@code null}
 * @param route ruta con plantilla, o {@code null}
 * @param httpStatus estado HTTP (solo {@code WRITE_REQUEST})
 * @param durationMs duración en milisegundos (solo {@code WRITE_REQUEST})
 * @param resultCode {@code OK}, {@code FAILED}, {@code DENIED} o {@code ERROR}
 * @param aggregateType tipo del agregado (solo {@code DATA_CHANGE})
 * @param aggregatePublicId {@code public_id} del registro (solo {@code DATA_CHANGE})
 * @param businessAction acción de negocio (solo {@code DATA_CHANGE})
 * @param versionFrom {@code row_version} anterior
 * @param versionTo {@code row_version} nuevo
 * @param changes campos cambiados ya protegidos, en JSON (solo {@code DATA_CHANGE})
 * @param errorCode código del problema (solo {@code WRITE_REQUEST})
 * @param details datos propios del tipo, en JSON
 */
public record AuditOutboxRow(
        String eventId,
        OffsetDateTime occurredAt,
        String entryType,
        String sourceApi,
        String actor,
        String clientIp,
        String correlationId,
        String httpMethod,
        String route,
        Integer httpStatus,
        Long durationMs,
        String resultCode,
        String aggregateType,
        String aggregatePublicId,
        String businessAction,
        Long versionFrom,
        Long versionTo,
        String changes,
        String errorCode,
        String details) {
}
