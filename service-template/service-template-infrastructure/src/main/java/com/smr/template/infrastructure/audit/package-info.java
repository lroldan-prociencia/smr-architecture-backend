/**
 * Auditoría hacia M0 {@code audit-monitoring} (ADR-026 y ADR-030): catálogo de agregados auditables
 * ({@code smr.audit.aggregates}), protección de valores y armado de la fila de {@code audit_outbox}, que el relay
 * publica como mensaje {@code audit-entry.v1}. Ninguna clase de dominio o aplicación conoce este paquete.
 */
package com.smr.template.infrastructure.audit;
