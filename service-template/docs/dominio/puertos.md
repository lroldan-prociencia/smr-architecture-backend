---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: vigente
---

# Puertos y adaptadores

Único puerto en [domain/port](../../service-template-domain/src/main/java/com/smr/template/domain/port/): [CatalogItemRepository.java](../../service-template-domain/src/main/java/com/smr/template/domain/port/CatalogItemRepository.java).

| Método del puerto | Contrato | Adaptador (`CatalogItemPersistenceAdapter`) | Statement MyBatis |
| :-- | :-- | :-- | :-- |
| `nextId()` | Reserva un `CatalogItemId` nuevo | `nextId()` sin transacción propia; `Math.toIntExact` sobre el valor de la secuencia | `nextId` |
| `findById(CatalogItemId)` | `Optional<CatalogItem>` | `@Transactional(readOnly = true)` | `selectById` |
| `search(CatalogItemCriteria)` | `CatalogItemPage` | `@Transactional(readOnly = true)`; ejecuta `search` y `count` | `search`, `count` |
| `insert(CatalogItem)` | `CatalogItemIdConflictException` si el id está en uso | `@Transactional`; traduce `DuplicateKeyException` | `insert` |
| `update(CatalogItem)` | `CatalogItemNotFoundException` si no existe | `@Transactional`; filas afectadas 0 -> 404 | `update` |
| `updateStatus(CatalogItemId, CatalogItemStatus)` | `CatalogItemNotFoundException` si no existe | `@Transactional`; filas afectadas 0 -> 404 | `updateStatus` |

Adaptador: [CatalogItemPersistenceAdapter.java](../../service-template-infrastructure/src/main/java/com/smr/template/infrastructure/persistence/CatalogItemPersistenceAdapter.java) (`@Repository`). Interfaz MyBatis: [CatalogItemMapper.java](../../service-template-infrastructure/src/main/java/com/smr/template/infrastructure/persistence/CatalogItemMapper.java); fila: [CatalogItemRow.java](../../service-template-infrastructure/src/main/java/com/smr/template/infrastructure/persistence/CatalogItemRow.java); detalle SQL en [mappers.md](../persistencia/mappers.md).

La traducción fila <-> dominio ocurre en el adaptador (`toDomain` / `toRow`, código 1/0 <-> `ACTIVE`/`INACTIVE`; un `id_lista_sup <= 0` o nulo se lee como "sin superior"; un código de estado distinto de 0/1 lanza `IllegalStateException`).

## Puertos primarios

No hay interfaces de entrada propias: el controlador [CatalogItemController](../../service-template-api/src/main/java/com/smr/template/api/adapter/CatalogItemController.java) invoca directamente a `CatalogItemService` (ver [casos-de-uso.md](../aplicacion/casos-de-uso.md)).

## Adaptadores sin puerto

No existen clientes HTTP, mensajería ni caché: los paquetes `client`, `messaging` y `cache` de infrastructure solo tienen `package-info`.

> **Pendiente:** Puertos de idempotencia y de Outbox/Inbox, a definir cuando se resuelvan las decisiones pendientes de [adr-resumen.md](../../../.claude/rules/adr-resumen.md) (almacén de claves y broker).
