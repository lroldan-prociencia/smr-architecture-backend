---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: vigente
---

# Modelo de dominio

Código en [service-template-domain](../../service-template-domain/src/main/java/com/smr/template/domain/). Sin frameworks ni Lombok (ver [modulos.md](../arquitectura/modulos.md)).

## Agregado y objetos de valor

```mermaid
classDiagram
    class CatalogItem {
        -CatalogItemId id
        -CatalogItemDetails details
        -CatalogItemStatus status
        +create(id, details) CatalogItem
        +update(details, status) void
        +deactivate() boolean
    }
    class CatalogItemId {
        <<record>>
        int value
    }
    class CatalogItemDetails {
        <<record>>
        String catalogType
        String code
        String description
        String siafCode
        Integer sortOrder
        String tag
        String concytecCode
        CatalogItemId parentId
    }
    class CatalogItemStatus {
        <<enum>>
        ACTIVE
        INACTIVE
    }
    class CatalogItemCriteria {
        <<record>>
        String catalogType
        CatalogItemStatus status
        int page
        int size
        +offset() long
    }
    class CatalogItemPage {
        <<record>>
        List~CatalogItem~ items
        long totalElements
    }
    CatalogItem --> CatalogItemId
    CatalogItem --> CatalogItemDetails
    CatalogItem --> CatalogItemStatus
    CatalogItemDetails --> CatalogItemId : parentId
    CatalogItemPage --> CatalogItem
```

| Tipo | Naturaleza | Invariantes | Fuente |
| :-- | :-- | :-- | :-- |
| `CatalogItem` | Entidad mutable (`final class`, no `record`); igualdad por `id` | `id`, `details` y `status` obligatorios; un ítem no puede ser su propio superior; nace `ACTIVE`; `deactivate()` devuelve `false` si ya estaba `INACTIVE` | [CatalogItem.java](../../service-template-domain/src/main/java/com/smr/template/domain/model/CatalogItem.java) |
| `CatalogItemId` | `record(int value)` | `value >= 1` | [CatalogItemId.java](../../service-template-domain/src/main/java/com/smr/template/domain/model/CatalogItemId.java) |
| `CatalogItemDetails` | `record` | `catalogType` obligatorio y no vacío; longitudes máximas: `catalogType` 30, `code` 30, `description` 300, `siafCode` 10, `tag` 100, `concytecCode` 10. `description` es opcional en dominio (ítems heredados sin ella); el contrato OpenAPI la exige | [CatalogItemDetails.java](../../service-template-domain/src/main/java/com/smr/template/domain/model/CatalogItemDetails.java) |
| `CatalogItemStatus` | `enum` `ACTIVE`, `INACTIVE` | — | [CatalogItemStatus.java](../../service-template-domain/src/main/java/com/smr/template/domain/model/CatalogItemStatus.java) |
| `CatalogItemCriteria` | `record` | `page >= 0`; `1 <= size <= 200` (`MAX_PAGE_SIZE`); `offset() = page * size` | [CatalogItemCriteria.java](../../service-template-domain/src/main/java/com/smr/template/domain/model/CatalogItemCriteria.java) |
| `CatalogItemPage` | `record`; copia defensiva de `items` | — | [CatalogItemPage.java](../../service-template-domain/src/main/java/com/smr/template/domain/model/CatalogItemPage.java) |

Las reglas que requieren consultar datos (existencia del superior, ciclos de jerarquía) viven en [CatalogItemService](../aplicacion/casos-de-uso.md), no en el agregado.

## Eventos de dominio

No hay eventos: [event/package-info.java](../../service-template-domain/src/main/java/com/smr/template/domain/event/package-info.java) es el único archivo del paquete. No existe Outbox (ADR-008) en este servicio.

## Jerarquía de excepciones y traducción HTTP

Base: [DomainException.java](../../service-template-domain/src/main/java/com/smr/template/domain/exception/DomainException.java) (`abstract`, `RuntimeException`). Traducción en [GlobalExceptionHandler.java](../../service-template-api/src/main/java/com/smr/template/api/exception/GlobalExceptionHandler.java); catálogo completo en [errores.md](../api/errores.md).

```mermaid
classDiagram
    RuntimeException <|-- DomainException
    DomainException <|-- ResourceNotFoundException
    DomainException <|-- BusinessRuleViolationException
    DomainException <|-- ConcurrencyConflictException
    ResourceNotFoundException <|-- CatalogItemNotFoundException
    BusinessRuleViolationException <|-- InvalidCatalogItemException
    BusinessRuleViolationException <|-- InvalidParentCatalogItemException
    ConcurrencyConflictException <|-- CatalogItemIdConflictException
```

| Excepción | Subtipo base | HTTP | Se lanza cuando | Fuente |
| :-- | :-- | :-- | :-- | :-- |
| `CatalogItemNotFoundException` | `ResourceNotFoundException` | 404 | El ítem no existe (servicio al cargar; adaptador si `UPDATE` afecta 0 filas) | [fuente](../../service-template-domain/src/main/java/com/smr/template/domain/exception/CatalogItemNotFoundException.java) |
| `InvalidCatalogItemException` | `BusinessRuleViolationException` | 422 | Violación de invariantes de `CatalogItemId`, `CatalogItemDetails`, `CatalogItem`, `CatalogItemCriteria` | [fuente](../../service-template-domain/src/main/java/com/smr/template/domain/exception/InvalidCatalogItemException.java) |
| `InvalidParentCatalogItemException` | `BusinessRuleViolationException` | 422 | Superior inexistente (`notFound`), auto-referencia (`selfReference`) o ciclo (`cycle`) | [fuente](../../service-template-domain/src/main/java/com/smr/template/domain/exception/InvalidParentCatalogItemException.java) |
| `CatalogItemIdConflictException` | `ConcurrencyConflictException` | 409 | `DuplicateKeyException` al insertar (secuencia desincronizada) | [fuente](../../service-template-domain/src/main/java/com/smr/template/domain/exception/CatalogItemIdConflictException.java) |

Bases semánticas: [ResourceNotFoundException](../../service-template-domain/src/main/java/com/smr/template/domain/exception/ResourceNotFoundException.java), [BusinessRuleViolationException](../../service-template-domain/src/main/java/com/smr/template/domain/exception/BusinessRuleViolationException.java), [ConcurrencyConflictException](../../service-template-domain/src/main/java/com/smr/template/domain/exception/ConcurrencyConflictException.java).

> **Pendiente:** `ConcurrencyConflictException` se usa hoy solo para colisión de identificador; el conflicto por `version` (bloqueo optimista, ADR-008) no existe hasta que el DBA agregue la columna (ver [solicitudes-dba.md](../persistencia/solicitudes-dba.md)).
