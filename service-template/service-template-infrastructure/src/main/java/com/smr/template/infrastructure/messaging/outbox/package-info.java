/**
 * Relay del outbox (ADR-011): toma lotes {@code PENDING} de {@code outbox_events} con {@code FOR UPDATE SKIP LOCKED},
 * los publica en RabbitMQ con publisher confirms y marca cada registro {@code PUBLISHED}, lo reprograma o lo deja
 * {@code FAILED}, todo en la misma transacción. {@code *-domain} y {@code *-application} no saben que existe.
 */
package com.smr.template.infrastructure.messaging.outbox;
