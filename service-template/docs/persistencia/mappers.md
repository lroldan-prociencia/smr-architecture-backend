---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-22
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

## Outbox de auditoría `audit_outbox` (ADR-026 y ADR-030)

Mapper: [AuditOutboxMapper.xml](../../service-template-infrastructure/src/main/resources/mapper/AuditOutboxMapper.xml). Tabla del estándar del DBA (`util.pr_create_audit_outbox`), una por esquema; la base local de la plantilla todavía no la tiene.

| Statement id | Tipo | Objeto | Descripción |
| :-- | :-- | :-- | :-- |
| `insert` | insert | `audit_outbox` | Entrada `DATA_CHANGE` o `WRITE_REQUEST` con `changes` y `details` como `jsonb`, `client_ip` como `inet` y `event_id`/`aggregate_public_id` como `uuid`. `entity_id`, `actor_role`, `db_user` y `trace_id` toman el valor por defecto de la base (`util.set_context`); `status`, `attempts` y `next_attempt_at`, el del outbox |

`CatalogItemPersistenceAdapter` llama a `AuditTrail` después de cada escritura que afectó una fila, dentro del mismo `@Transactional`: compara las filas `CatalogItemRow` anterior y nueva (sin `id` ni `version`) y registra solo los campos cambiados, con el nombre de la columna en `snake_case`, la acción `CREATE`, `UPDATE` o `DEACTIVATE` y `version_from`/`version_to`. Las columnas `*_enc` y los campos sensibles van como `"changed"`, las cuentas con los últimos 4 dígitos, y los secretos y las columnas `*_hash` no van (salvo las declaradas en `hash-fields`). El filtro de la API guarda las escrituras fallidas (`WRITE_REQUEST`) con la ruta con plantilla.

> **Pendiente (ADR-030):** la tabla heredada `lista` no tiene `public_id`, así que la plantilla envía su id numérico en `aggregate_public_id`, que en la base del DBA es `uuid`. Sobre una tabla del DBA se envía el `public_id`.

## Relay del outbox (ADR-011)

Mappers: [OutboxRelayMapper.xml](../../service-template-infrastructure/src/main/resources/mapper/OutboxRelayMapper.xml) (`outbox_events`, eventos y tareas) y [AuditOutboxRelayMapper.xml](../../service-template-infrastructure/src/main/resources/mapper/AuditOutboxRelayMapper.xml) (`audit_outbox`). Un `OutboxRelay` por tabla, creados en `MessagingConfig`; todas las sentencias corren en la transacción de `OutboxRelay.relayBatch` y nunca borran registros (la retención es de ADR-014). Estados del DBA (ADR-030 §5): `FAILED` se reintenta y `DEAD` es el final.

| Statement id | Tipo | Objeto | Descripción |
| :-- | :-- | :-- | :-- |
| `lockPendingBatch` | select | `outbox_events`, `audit_outbox` | Hasta `batch-size` registros `PENDING` o `FAILED` con `next_attempt_at <= now()`, por `occurred_at`, con `FOR UPDATE SKIP LOCKED`. En `audit_outbox` el cuerpo es la fila en JSON (`to_jsonb`) sin sus columnas de control (`id`, `status`, `attempts`, `next_attempt_at`, `published_at`, `last_error`): el mensaje `audit-entry.v1` 2.0.0; el exchange y la routing key vienen de `smr.audit` |
| `markPublished` | update | `outbox_events`, `audit_outbox` | Confirmado por el broker: `PUBLISHED` y `published_at` |
| `reschedule` | update | `outbox_events`, `audit_outbox` | Rechazado, sin confirmación a tiempo o devuelto sin ruta: `FAILED`, suma un intento, programa el siguiente (exponencial con jitter) y guarda `last_error` (máx. 1000 caracteres, sin cuerpo) |
| `markDead` | update | `outbox_events`, `audit_outbox` | Intentos agotados: `DEAD` y `log.error` con el `event_id` (alarma). Se reprocesa con un procedimiento operativo que lo devuelve a `PENDING` |
