---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: vigente
---

# Casos de uso

Servicio: [CatalogItemService.java](../../service-template-application/src/main/java/com/smr/template/application/service/CatalogItemService.java), clase plana (Lombok `@RequiredArgsConstructor`/`@Slf4j`, sin Spring). Registro como bean en [UseCaseConfig.java](../../service-template-bootstrap/src/main/java/com/smr/template/config/UseCaseConfig.java) (`catalogItemService(CatalogItemRepository)`).

| Comando / consulta | Método | Puertos usados | Transacción | Eventos | `operationId` |
| :-- | :-- | :-- | :-- | :-- | :-- |
| [ListCatalogItemsQuery](../../service-template-application/src/main/java/com/smr/template/application/query/ListCatalogItemsQuery.java) | `listCatalogItems` | `CatalogItemRepository.search` | `readOnly` en el adaptador | — | `listCatalogItems` |
| [GetCatalogItemQuery](../../service-template-application/src/main/java/com/smr/template/application/query/GetCatalogItemQuery.java) | `getCatalogItem` | `findById` | `readOnly` en el adaptador | — | `getCatalogItem` |
| [CreateCatalogItemCommand](../../service-template-application/src/main/java/com/smr/template/application/command/CreateCatalogItemCommand.java) | `createCatalogItem` | `findById` (superior), `nextId`, `insert` | Solo `insert` es transaccional | — (log `info` con `catalogItemId`) | `createCatalogItem` |
| [UpdateCatalogItemCommand](../../service-template-application/src/main/java/com/smr/template/application/command/UpdateCatalogItemCommand.java) | `updateCatalogItem` | `findById` (ítem y ancestros), `update` | Solo `update` es transaccional | — | `updateCatalogItem` |
| [DeactivateCatalogItemCommand](../../service-template-application/src/main/java/com/smr/template/application/command/DeactivateCatalogItemCommand.java) | `deactivateCatalogItem` | `findById`, `updateStatus` | Solo `updateStatus` | — | `deactivateCatalogItem` |

Cada operación de adaptador abre su propia transacción; el caso de uso no agrupa varias escrituras, por lo que no hay decorador `TransactionTemplate` en bootstrap.

## Reglas de aplicación

- **Superior inexistente** (crear y actualizar): `InvalidParentCatalogItemException.notFound`.
- **Ciclos** (solo actualizar): recorre los ancestros de `parentId` hasta la raíz con un conjunto de visitados (evita bucles por datos heredados); si encuentra el propio ítem lanza `InvalidParentCatalogItemException.cycle`.
- **Desactivar es idempotente**: si el ítem ya está `INACTIVE`, `deactivate()` devuelve `false` y no se escribe.
- **Actualizar** reemplaza todos los campos editables y el estado (semántica PUT).

## Secuencia: crear ítem

```mermaid
sequenceDiagram
    participant C as Consumidor
    participant K as CatalogItemController
    participant S as CatalogItemService
    participant R as CatalogItemRepository
    C->>K: POST /v1/catalog-items (scope catalog-items:write)
    K->>S: createCatalogItem(CreateCatalogItemCommand)
    opt parentId informado
        S->>R: findById(parentId)
    end
    S->>R: nextId()
    S->>R: insert(CatalogItem ACTIVE)
    R-->>S: ok / CatalogItemIdConflictException (409)
    S-->>K: CatalogItem
    K-->>C: 201 + Location + body
```

## Secuencia: actualizar ítem

```mermaid
sequenceDiagram
    participant K as CatalogItemController
    participant S as CatalogItemService
    participant R as CatalogItemRepository
    K->>S: updateCatalogItem(UpdateCatalogItemCommand)
    S->>R: findById(id)
    R-->>S: CatalogItem / 404
    S->>S: item.update(details, status)
    loop ancestros hasta la raiz
        S->>R: findById(ancestro)
    end
    S->>R: update(item)
    S-->>K: CatalogItem
```

## Ausencias respecto a ADR-008

> **Pendiente:** `Idempotency-Key` en `POST` (decisión pendiente del almacén en [adr-resumen.md](../../../.claude/rules/adr-resumen.md); el contrato declara el parámetro `IdempotencyKey` en `components` pero ningún endpoint lo referencia).

> **Pendiente:** Bloqueo optimista con `version`; mientras tanto gana la última escritura (lectura y escritura en `updateCatalogItem` no son atómicas). Depende del DBA ([solicitudes-dba.md](../persistencia/solicitudes-dba.md)).

> **Pendiente:** Transactional Outbox/eventos de integración: no hay eventos de dominio ni broker definido.
