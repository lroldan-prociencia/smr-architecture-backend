---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: vigente
---

# Endpoints REST

Fuente de verdad: [service-template-v1.yaml](../../service-template-api/src/main/resources/openapi/service-template-v1.yaml) (OpenAPI 3.1.0, `info.version` 1.0.0). Este documento solo la resume. Adaptador: [CatalogItemController.java](../../service-template-api/src/main/java/com/smr/template/api/adapter/CatalogItemController.java) (implementa la interfaz generada `CatalogItemsApi`); traducción DTO <-> comando en [CatalogItemApiMapper.java](../../service-template-api/src/main/java/com/smr/template/api/adapter/CatalogItemApiMapper.java).

Seguridad global: esquema `bearerAuth` (JWT). Autorización por método con `@PreAuthorize`: lectura `hasAuthority('SCOPE_catalog-items:read')`, escritura `hasAuthority('SCOPE_catalog-items:write')`. Todas las respuestas incluyen `X-Correlation-Id` (ver [observabilidad](../operacion/observabilidad.md)).

| `operationId` | Método y ruta | Seguridad (`@PreAuthorize`) | `Idempotency-Key` | Respuestas declaradas en el contrato |
| :-- | :-- | :-- | :-- | :-- |
| `listCatalogItems` | `GET /v1/catalog-items` | `catalog-items:read` | No aplica | 200 `CatalogItemPage`, 400 |
| `createCatalogItem` | `POST /v1/catalog-items` | `catalog-items:write` | No (pendiente) | 201 + `Location` + `CatalogItemResponse`, 400, 409, 422 |
| `getCatalogItem` | `GET /v1/catalog-items/{catalogItemId}` | `catalog-items:read` | No aplica | 200, 400, 404 |
| `updateCatalogItem` | `PUT /v1/catalog-items/{catalogItemId}` | `catalog-items:write` | No aplica (PUT) | 200, 400, 404, 422 |
| `deactivateCatalogItem` | `DELETE /v1/catalog-items/{catalogItemId}` | `catalog-items:write` | No aplica | 204, 400, 404 |

Los errores se devuelven como `application/problem+json` (ver [errores.md](errores.md)). Todas las operaciones declaran 401 (token ausente o inválido), 403 (scope insuficiente) y 500 (error técnico inesperado) (ver [errores.md](errores.md)).

## Parámetros y validaciones

- `listCatalogItems`: `catalogType` (string, 1..30), `status` (`ACTIVE`|`INACTIVE`), `page` (int32, >= 0, por defecto 0), `size` (int32, 1..200, por defecto 50). Orden fijo: `entidad`, `orden_lista` (nulos al final), `id_lista`. Respuesta `CatalogItemPage`: `items`, `page`, `size`, `totalElements`.
- `{catalogItemId}`: int32, mínimo 1.
- `CatalogItemCreateRequest`: obligatorios `catalogType` y `description`; opcionales `code`, `siafCode`, `sortOrder`, `tag`, `concytecCode`, `parentId` (>= 1). Los ítems nuevos nacen `ACTIVE`.
- `CatalogItemUpdateRequest`: igual que el anterior, más `status` obligatorio. PUT reemplaza todo: los opcionales omitidos quedan vacíos.
- `deactivateCatalogItem`: eliminación lógica (`estado_lista = 0`), idempotente: repetirla responde 204 sin cambios.
- Longitudes máximas: ver esquemas en el YAML y [modelo.md](../dominio/modelo.md).

## Ejemplos (valores ficticios)

Creación: `POST /v1/catalog-items` con `{"catalogType":"MONEDA","code":"XXX","description":"Moneda de prueba"}` responde `201`, `Location: /v1/catalog-items/{catalogItemId}` y el `CatalogItemResponse` con `status: ACTIVE`.

## Pendientes y observaciones del contrato

> **Pendiente:** Incluir `Idempotency-Key` en `createCatalogItem` cuando exista el almacén de idempotencia (ADR pendiente). Hoy `components.parameters.IdempotencyKey` está declarado pero sin uso.

> **Pendiente:** Configurar los scopes `catalog-items:read` y `catalog-items:write` en el servidor de autorización (responsable: equipo de seguridad/IdP).

