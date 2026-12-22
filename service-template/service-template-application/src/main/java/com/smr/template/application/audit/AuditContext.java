package com.smr.template.application.audit;

import java.util.Objects;
import java.util.Optional;

/**
 * Contexto de auditoría de la operación en curso (ADR-026 §3.5.1): actor, IP de origen, ruta con plantilla, método,
 * {@code operationId} y {@code correlationId}. Son los mismos datos que la API fija en la base con
 * {@code util.set_context} (ADR-030) y los que el adaptador guarda en {@code audit_outbox}.
 *
 * <p>Viaja en el {@code ScopedValue} {@link #CURRENT}, sin pasar por los comandos ni por los puertos. Lo fijan:
 * <ul>
 *   <li>el filtro de {@code *-api}, con el actor del JWT ({@code USER} o {@code SERVICE});</li>
 *   <li>los consumidores de mensajes, con {@link #forService} (actor {@code SERVICE}, sin IP ni ruta);</li>
 *   <li>las tareas programadas, con {@link #forSystem} (actor {@code SYSTEM}).</li>
 * </ul>
 * Cada hilo ve solo el valor que fijó su operación: no hay estado compartido entre peticiones. Un hilo nuevo
 * (por ejemplo un ejecutor) no lo hereda: se pasa explícito.
 *
 * @param actorType tipo de actor
 * @param actorId {@code sub} del token, {@code client_id} del servicio o nombre de la tarea
 * @param clientId {@code client_id} del token, si lo hay
 * @param onBehalfOf persona por la que actúa un servicio (M08, ADR-021), si la hay
 * @param sourceIp IP de origen; va en claro en {@code audit_outbox.client_ip} (ADR-026 §3.4)
 * @param route ruta con plantilla del contrato ({@code /v1/catalog-items/{catalogItemId}}), nunca con valores ni
 *     parámetros de consulta; {@code null} si la petición no corresponde a ninguna operación
 * @param httpMethod método HTTP
 * @param operationId {@code operationId} del contrato, o el evento o tarea que originó la operación
 * @param correlationId {@code X-Correlation-Id}
 */
public record AuditContext(ActorType actorType, String actorId, String clientId, String onBehalfOf, String sourceIp,
        String route, String httpMethod, String operationId, String correlationId) {

    /** Contexto de la operación en curso. */
    public static final ScopedValue<AuditContext> CURRENT = ScopedValue.newInstance();

    public AuditContext {
        Objects.requireNonNull(actorType, "actorType");
        Objects.requireNonNull(actorId, "actorId");
    }

    /** Contexto de un consumidor de mensajes: actor {@code SERVICE} (el productor del mensaje). */
    public static AuditContext forService(String producer, String onBehalfOf, String messageType, String correlationId) {
        return new AuditContext(ActorType.SERVICE, producer, null, onBehalfOf, null, null, null, messageType,
                correlationId);
    }

    /** Contexto de una tarea programada: actor {@code SYSTEM}. */
    public static AuditContext forSystem(String taskName, String correlationId) {
        return new AuditContext(ActorType.SYSTEM, taskName, null, null, null, null, null, taskName, correlationId);
    }

    /**
     * Contexto de la operación en curso.
     *
     * @throws IllegalStateException si nadie lo fijó: un cambio auditado sin actor es un error de programación
     */
    public static AuditContext current() {
        if (!CURRENT.isBound()) {
            throw new IllegalStateException("No hay contexto de auditoría: la operación no se inició desde el filtro, "
                    + "un consumidor de mensajes ni una tarea programada.");
        }
        return CURRENT.get();
    }

    /** Contexto de la operación en curso, si existe. */
    public static Optional<AuditContext> find() {
        return CURRENT.isBound() ? Optional.of(CURRENT.get()) : Optional.empty();
    }

    /** Copia con la persona por la que actúa un servicio (la fija el adaptador REST al recibir el comando de M08). */
    public AuditContext withOnBehalfOf(String personId) {
        return new AuditContext(actorType, actorId, clientId, personId, sourceIp, route, httpMethod, operationId,
                correlationId);
    }
}
