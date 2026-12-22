package com.smr.template.domain.port;

/**
 * Puerto de auditoría de cambios ({@code DATA_CHANGE}, ADR-026). Lo llama el adaptador de persistencia de un
 * agregado auditado dentro de la misma transacción que el cambio, después de que la escritura afectó una fila.
 *
 * <p>El dominio no conoce el mensaje ni el destino: el adaptador toma el actor, la IP y la ruta del contexto de la
 * petición, protege los valores y guarda la entrada en {@code audit_outbox} de la propia API, cuyo relay la envía a
 * M0 {@code audit-monitoring}. Si la transacción se revierte, no queda entrada.
 */
public interface AuditTrail {

    /**
     * Registra el cambio de un agregado. Una entrada sin campos cambiados no se registra.
     *
     * @throws IllegalStateException si no hay contexto de auditoría o el agregado no está en el catálogo de la API
     */
    void record(AuditEntry entry);
}
