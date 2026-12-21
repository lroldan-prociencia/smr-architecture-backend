---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-16
status: vigente
---

# Persistencia MyBatis

Mapper XML: [CatalogItemMapper.xml](../../service-template-infrastructure/src/main/resources/mapper/CatalogItemMapper.xml). Interfaz sin SQL en anotaciones: [CatalogItemMapper.java](../../service-template-infrastructure/src/main/java/com/smr/template/infrastructure/persistence/CatalogItemMapper.java). Adaptador: [CatalogItemPersistenceAdapter.java](../../service-template-infrastructure/src/main/java/com/smr/template/infrastructure/persistence/CatalogItemPersistenceAdapter.java). Configuración: `mybatis.mapper-locations=classpath*:mapper/**/*.xml`, `map-underscore-to-camel-case=true`, `default-statement-timeout=5` ([application.yml](../../service-template-bootstrap/src/main/resources/application.yml)).

## Tabla heredada `lista`

El SQL no lleva prefijo de esquema: se resuelve por `currentSchema` de la URL de conexión (esquema `bytsscom_bytcore`, definido fuera del repo). El servicio solo usa DML sobre una tabla existente; no hay vistas ni rutinas `CALLABLE`.

| Columna | Campo de dominio / fila | Notas |
| :-- | :-- | :-- |
| `id_lista` | `id` | Clave; nuevo id por `nextval('lista_idlista_seq')` |
| `entidad` | `catalogType` | Tipo de catálogo |
| `cod_lista` | `code` | |
| `desc_lista` | `description` | |
| `estado_lista` | `status` | 1 = `ACTIVE`, 0 = `INACTIVE` |
| `cod_siaf` | `siafCode` | |
| `orden_lista` | `sortOrder` | |
| `tag_lista` | `tag` | |
| `cod_concytec` | `concytecCode` | |
| `id_lista_sup` | `parentId` | Valores <= 0 o nulos se leen como "sin superior" |

`embedding_descripcion` no se lee ni se escribe ([CatalogItemRow.java](../../service-template-infrastructure/src/main/java/com/smr/template/infrastructure/persistence/CatalogItemRow.java)). El trigger `tg_lista` solo audita en `public.tbl_audit_iud`.

## Statements

| Statement id | Tipo | Objeto | Descripción |
| :-- | :-- | :-- | :-- |
| `nextId` | select | secuencia `lista_idlista_seq` | `SELECT nextval(...)` |
| `selectById` | select | `lista` | Columnas explícitas (`catalogItemColumns`) con `resultMap` por constructor |
| `search` | select | `lista` | Filtros opcionales `entidad` y `estado_lista`; `ORDER BY entidad, orden_lista NULLS LAST, id_lista`; `LIMIT`/`OFFSET` |
| `count` | select | `lista` | `count(*)` con el mismo filtro |
| `insert` | insert | `lista` | Todas las columnas funcionales con `id_lista` explícito |
| `update` | update | `lista` | Reemplaza todas las columnas editables incluido `estado_lista` |
| `updateStatus` | update | `lista` | Solo `estado_lista` (eliminación lógica) |

Todos los parámetros usan `#{...}` (sin `${...}`) y no hay `SELECT *`.

## Transacciones y errores

- `findById` y `search`: `@Transactional(readOnly = true)`; `insert`, `update`, `updateStatus`: `@Transactional`; `nextId` sin transacción propia.
- `DuplicateKeyException` en `insert` -> `CatalogItemIdConflictException` (409).
- Filas afectadas 0 en `update`/`updateStatus` -> `CatalogItemNotFoundException` (404).
- Sin bloqueo optimista: la tabla no tiene `version`; el `UPDATE` filtra solo por `id_lista`.

> **Pendiente:** Hasta que el DBA resincronice `lista_idlista_seq`, crear puede responder 409; reintentar avanza la secuencia ([solicitudes-dba.md](solicitudes-dba.md)).

> **Pendiente:** Bloqueo optimista con `WHERE id_lista = #{id} AND version = #{version}` cuando exista `lista.version` (solicitado al DBA).

## Outbox `outbox_events` (auditoría, ADR-026)

Mapper: [OutboxEventMapper.xml](../../service-template-infrastructure/src/main/resources/mapper/OutboxEventMapper.xml). Tabla pedida al DBA el 2026-12-16 ([solicitudes-dba.md](solicitudes-dba.md)).

| Statement id | Tipo | Objeto | Descripción |
| :-- | :-- | :-- | :-- |
| `insert` | insert | `outbox_events` | Mensaje `audit-entry.v1` con `payload` y `headers` como `jsonb`; estado `PENDING` por defecto |

`CatalogItemPersistenceAdapter` llama a `AuditTrail` después de cada escritura que afectó una fila, dentro del mismo `@Transactional`: compara las filas `CatalogItemRow` anterior y nueva (sin `id` ni `version`) y registra solo los campos cambiados, con la acción `CREATE`, `UPDATE` o `DEACTIVATE`. Lo publica el relay (ADR-011), con el mapper siguiente.

## Relay del outbox (ADR-011)

Mapper: [OutboxRelayMapper.xml](../../service-template-infrastructure/src/main/resources/mapper/OutboxRelayMapper.xml). Todas las sentencias corren en la transacción de `OutboxRelay.relayBatch`; nunca borra registros (la retención es de ADR-014).

| Statement id | Tipo | Objeto | Descripción |
| :-- | :-- | :-- | :-- |
| `lockPendingBatch` | select | `outbox_events` | Hasta `batch-size` registros `PENDING` con `next_attempt_at <= now()`, por `occurred_at`, con `FOR UPDATE SKIP LOCKED` (índice parcial `ix_outbox_events_pending`) |
| `markPublished` | update | `outbox_events` | Confirmado por el broker: `PUBLISHED` y `published_at` |
| `reschedule` | update | `outbox_events` | Rechazado, sin confirmación a tiempo o devuelto sin ruta: suma un intento, programa el siguiente (exponencial con jitter) y guarda `last_error` (máx. 1000 caracteres, sin cuerpo) |
| `markFailed` | update | `outbox_events` | Intentos agotados: `FAILED` y `log.error` con el `event_id`. Se reprocesa con un procedimiento operativo que lo devuelve a `PENDING` |
