/**
 * Auditoría hacia M0 {@code audit-monitoring} (ADR-026): catálogo de agregados auditables
 * ({@code smr.audit.aggregates}), protección de valores, cifrado híbrido con la clave pública de M0 y armado del
 * mensaje {@code audit-entry.v1} que se guarda en {@code outbox_events}. Ninguna clase de dominio o aplicación
 * conoce este paquete.
 */
package com.smr.template.infrastructure.audit;
