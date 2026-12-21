package com.smr.template.infrastructure.persistence;

import java.time.OffsetDateTime;

/**
 * Fila nueva de {@code outbox_events} (ADR-011). Estado, intentos y próximo intento toman su valor por defecto
 * ({@code PENDING}, {@code 0}, {@code now()}).
 *
 * @param eventId id del mensaje (UUID; en la auditoría, el {@code auditEntryId})
 * @param aggregateType tipo de agregado
 * @param aggregateId id del agregado
 * @param exchange exchange de destino
 * @param routingKey routing key
 * @param payload cuerpo JSON
 * @param headers cabeceras JSON ({@code correlation_id})
 * @param occurredAt cuándo se generó
 */
public record OutboxEventRow(String eventId, String aggregateType, String aggregateId, String exchange,
        String routingKey, String payload, String headers, OffsetDateTime occurredAt) {
}
