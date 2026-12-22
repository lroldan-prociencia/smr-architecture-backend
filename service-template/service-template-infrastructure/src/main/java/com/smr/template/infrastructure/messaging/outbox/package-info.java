/**
 * Relay del outbox (ADR-011): toma lotes {@code PENDING} y {@code FAILED} vencidos de {@code outbox_events} y de
 * {@code audit_outbox} con {@code FOR UPDATE SKIP LOCKED}, los publica en RabbitMQ con publisher confirms y marca cada
 * registro {@code PUBLISHED}, lo reprograma como {@code FAILED} o lo deja {@code DEAD} (estados del DBA, ADR-030),
 * todo en la misma transacción. {@code *-domain} y {@code *-application} no saben que existe.
 */
package com.smr.template.infrastructure.messaging.outbox;
