---
name: crear-adr
description: Documenta una nueva Decisión de Arquitectura (ADR) en español dentro de docs/adr/ usando la plantilla oficial y actualiza la tabla resumen en .claude/rules/adr-resumen.md.
---

# Creación de Registro de Decisión de Arquitectura (ADR)

1. Determina el siguiente número correlativo (`ADR-NNN`, tres dígitos) como el mayor entre la tabla de `.claude/rules/adr-resumen.md` y los archivos de `docs/adr/` (ADR-001 a ADR-008 solo existen en la tabla resumen). Si el tema figura en "Decisiones Pendientes", retíralo de esa lista al registrarlo.
2. Lee la plantilla `.claude/skills/crear-adr/plantilla-adr.md`.
3. Redacta en **español** el nuevo archivo `docs/adr/ADR-{NUMERO}-{slug-en-minusculas}.md` cubriendo el tema solicitado en `$ARGUMENTS` (recuerda que para escribir en `docs/` debes solicitar confirmación al usuario según `.claude/settings.json`).
4. Actualiza la tabla de `.claude/rules/adr-resumen.md` agregando una fila concisa con el `ID`, `Título`, `Estado` y `Decisión y Justificación Técnica`.
