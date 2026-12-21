package com.smr.template.infrastructure.audit;

/** Si un agregado auditable se puede quitar desde la pantalla de M0 (ADR-026 §3.6). */
public enum AuditClass {
    /** Siempre se audita: datos personales, roles y permisos, cuentas bancarias y dinero. */
    MANDATORY,
    /** Se audita si M0 lo tiene activo; el filtro lo aplica M0 al consumir. */
    OPTIONAL
}
