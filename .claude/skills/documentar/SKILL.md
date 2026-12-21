---
name: documentar
description: Genera o actualiza la documentación versionada de arquitectura de un microservicio en <servicio>/docs/ delegando en @documentador-backend. Modos completo, incremental (por defecto) y release <version>.
---

# Documentación Versionada del Microservicio

Argumentos (`$ARGUMENTS`): `[servicio] [completo | release <version>]`. Ejemplos: `/documentar`, `/documentar service-template completo`, `/documentar service-template release 1.0.0`.

## Paso 1: Resolver servicio y modo

1. **Servicio:** el indicado en `$ARGUMENTS`; si no se indica y solo existe una carpeta con `pom.xml` padre (`<modules>`) en la raíz del repositorio, usa esa. Si hay varias, pregunta.
2. **Modo:**
   - `completo` → regenera toda la estructura.
   - `release <version>` → cierra el `CHANGELOG.md` para esa versión. Antes, verifica que `<version>` coincida con la `<version>` del `pom.xml` padre (sin `-SNAPSHOT`); si no coincide, avisa y no continúes.
   - Sin modo → incremental. Si `<servicio>/docs/` no existe, cambia a completo.

## Paso 2: Contexto de versión

Obtén y pasa al agente:

- `serviceVersion`: `<version>` del `pom.xml` padre del servicio.
- `apiVersion`: `info.version` de `<servicio>/*-api/src/main/resources/openapi/*-v1.yaml`.
- `documentedCommit`: `git rev-parse --short HEAD` (o `sin-commits` si el repositorio aún no tiene commits).
- Lista de archivos cambiados (`git diff --name-only <documentedCommit previo>..HEAD -- <servicio>/` y `git status --porcelain -- <servicio>/`) en modo incremental.

## Paso 3: Delegar en `@documentador-backend`

Invoca al subagente con el servicio, el modo y el contexto del Paso 2. Recuérdale que solo escribe en `<servicio>/docs/**`.

## Paso 4: Entrega

Resume en español:

- Documentos creados o actualizados.
- Entrada añadida al `CHANGELOG.md`.
- `Pendiente` abiertos.
- Hallazgos de inconsistencia (código vs. contrato vs. `.claude/rules/`), que **no** se corrigen en este skill: propone al usuario resolverlos con el agente especialista correspondiente.
