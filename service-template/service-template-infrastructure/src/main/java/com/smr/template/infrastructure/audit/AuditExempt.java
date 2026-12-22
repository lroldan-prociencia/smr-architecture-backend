package com.smr.template.infrastructure.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marca un adaptador de persistencia de un puerto {@code *Repository} que no audita sus cambios (ADR-026 §3.6, regla
 * opt-out del 22/12/2026).
 *
 * <p>Por defecto, todo agregado de negocio que la API escribe se audita: su adaptador llama a
 * {@link com.smr.template.domain.port.AuditTrail} y M0 decide con {@code audit_policies} qué guarda. Esta anotación
 * es la única forma de no hacerlo, solo por una de las causas de {@link Reason}, y la prueba ArchUnit
 * {@code shouldAuditEveryAggregateRepositoryAdapter} rechaza cualquier otro adaptador que no use {@code AuditTrail}.
 *
 * <p>No sirve para dejar de auditar un agregado de negocio por su volumen: eso lo decide la UTI en M0, quitándolo si
 * es opcional. Los campos técnicos que no se auditan dentro de un agregado auditado (ADR-026 §3.5.1) se excluyen en
 * el propio adaptador, no con esta anotación.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface AuditExempt {

    /** Causa admitida para no auditar. */
    Reason reason();

    /** Explicación en español de por qué aplica la causa (qué sistema es el dueño del dato, qué se proyecta). */
    String detail();

    /** Causas admitidas (ADR-026 §3.6). */
    enum Reason {
        /** Copia sincronizada de otro sistema o de otra API (metas de SIAF, catálogos de M01): el dueño la audita. */
        SYNCHRONIZED_COPY,
        /** Modelo de lectura o proyección que se reconstruye desde la fuente: no es el registro de verdad. */
        READ_MODEL,
        /** Datos técnicos sin significado de negocio (estado de procesos internos, coordinación, cachés). */
        TECHNICAL_DATA
    }
}
