package com.smr.template.application.audit;

/**
 * Registra las peticiones de escritura que fallaron ({@code WRITE_REQUEST}, ADR-026 §3.5.2). Lo llama el filtro de
 * {@code *-api} al terminar la respuesta.
 *
 * <p>La implementación guarda la entrada en el outbox propio, en una transacción corta aparte y detrás de un
 * bulkhead. Nunca lanza excepciones: si no puede guardarla, la envía al logger {@code AUDIT}.
 */
public interface FailedWriteAudit {

    void record(FailedWriteRequest request);
}
