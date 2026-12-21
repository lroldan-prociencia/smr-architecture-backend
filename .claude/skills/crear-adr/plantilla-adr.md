# ADR-{NUMERO}: {Titulo corto de la decision}

- **Estado:** Propuesto | Aceptado | Deprecado | Reemplazado por ADR-XXX
- **Fecha:** {YYYY-MM-DD}
- **Contexto / Módulo afectado:** {service-a / domain / infrastructure / api}
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

Describe en español el problema técnico o arquitectónico que motiva esta decisión y las restricciones aplicables (ej. gobierno DBA, Java 25, latencia, consistencia).

## 2. Opciones Evaluadas

1. **Opción A (Elegida):** Descripción breve, ventajas y desventajas.
2. **Opción B:** Descripción breve, ventajas y desventajas.

## 3. Decisión Tomada

Explica claramente qué patrón, librería o diseño se adopta y cómo se implementa dentro de la arquitectura hexagonal.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:** Beneficios esperados.
- **Riesgos / Compensaciones:** Qué cuidados operativos o de código requiere (ej. límites de pool, idempotencia, invalidación de caché).
- **Verificación:** Cómo se valida (prueba ArchUnit, regla en `.claude/rules/` o test de integración).
