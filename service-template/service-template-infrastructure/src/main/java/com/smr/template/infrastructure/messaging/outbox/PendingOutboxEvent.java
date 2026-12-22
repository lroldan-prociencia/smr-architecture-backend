package com.smr.template.infrastructure.messaging.outbox;

import java.time.OffsetDateTime;

/**
 * Registro {@code PENDING} o {@code FAILED} de {@code outbox_events} o {@code audit_outbox} tomado por el relay.
 *
 * @param eventId id del mensaje; se publica como {@code message_id}
 * @param exchange exchange de destino
 * @param routingKey routing key; se publica también como {@code type}
 * @param payload cuerpo JSON
 * @param headers cabeceras JSON ({@code correlation_id} y traza), o {@code null}
 * @param attempts intentos ya hechos
 * @param occurredAt cuándo se generó; se publica como {@code timestamp}
 */
public record PendingOutboxEvent(String eventId, String exchange, String routingKey, String payload, String headers,
        int attempts, OffsetDateTime occurredAt) {
}
