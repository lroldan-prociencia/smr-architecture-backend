---
name: analisis-impacto-contrato
description: Analiza los cambios realizados o propuestos en los contratos OpenAPI (openapi/*.yaml) para detectar breaking changes, validar estándares de Springdoc/Bean Validation y evaluar impacto en consumidores.
---

# Análisis de Impacto en Contrato OpenAPI

Evalúa los cambios en `*-api/src/main/resources/openapi/*.yaml` (`$ARGUMENTS` o `git diff -- "**/openapi/*.yaml"`):

## Paso 1: Detección de Cambios Incompatibles (_Breaking Changes_)

Clasifica cada modificación detectada en el contrato:

- **Ruptura Crítica (Breaking Change — requiere nueva versión `/v2/` o coordinación previa):**
  - Eliminación o renombrado de rutas (`/v1/...`), métodos HTTP o `operationId`.
  - Eliminación o cambio de tipo de datos en campos de respuesta (`200`/`201`).
  - Incorporación de nuevos campos `required` en peticiones (`Request`) o parámetros obligatorios sin valor por defecto.
  - Endurecimiento de reglas de **Bean Validation** (`maxLength` menor, `pattern` más estricto, reducción de valores en un `enum` de petición).
  - **Nuevos valores en un `enum` de respuesta** (los consumidores con `switch` exhaustivo o deserialización estricta fallan).
  - Campo de respuesta que pasa de `required` a opcional o admite `null`.
  - Cambio de esquema de seguridad o de scopes exigidos, y cambio de códigos de estado de éxito (`200` → `201`/`204`).
- **Cambio Compatible (Non-Breaking):**
  - Nuevos endpoints, nuevos campos opcionales en `Request` o nuevos campos adicionales en `Response`.

## Paso 2: Validación de Estándares del Contrato

Verifica que el cambio cumpla con `.claude/rules/api-openapi.md` y `.claude/rules/glosario.md`:

1. Rutas, `operationId` y propiedades JSON en **inglés `camelCase`**.
2. `summary`, `description` y ejemplos funcionales de **Springdoc** redactados en **español**.
3. Respuestas de error estandarizadas usando `ProblemDetail` (`400`, `401`, `403`, `404`, `409`, `422`, `500`).

## Paso 3: Plan de Acción y Impacto en Capas Internas

1. Lista qué adaptadores en `*-api`, casos de uso en `*-application` y pruebas en `*-contract-tests` deben actualizarse.
2. Indica si se requiere una **Especificación Técnica para el DBA** (`/solicitud-dba`) en caso de que el contrato exija nuevos datos persistidos.
