---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-16
status: vigente
---

# Solicitudes al DBA

Registro de especificaciones generadas con `/solicitud-dba`. El backend no ejecuta DDL (ver [CLAUDE.md](../../../.claude/CLAUDE.md) y [infraestructura-persistencia-cache.md](../../../.claude/rules/infraestructura-persistencia-cache.md)).

| Fecha | Objetos solicitados | Caso de uso | Estado |
| :-- | :-- | :-- | :-- |
| 2026-12-16 | Tabla técnica `outbox_events` (ADR-011) y su índice de sondeo, en el esquema de la conexión de la plantilla (`bytsscom_bytcore` de la copia local de SmartSIG), solo en el ambiente local de la plantilla. | Auditoría de cambios de `CatalogItem` y de escrituras fallidas hacia M0 (ADR-026): el adaptador guarda el mensaje cifrado en el outbox, en la transacción del cambio | `Reemplazada` (2026-12-22: la auditoría va a `audit_outbox`, ADR-030) |
| 2026-12-08 | (1) Resincronizar `lista_idlista_seq` (`last_value` 20601 < `max(id_lista)` 21464) y asignarla como `DEFAULT` de `lista.id_lista`. (2) Nueva columna `lista.version BIGINT NOT NULL DEFAULT 1` para bloqueo optimista (ADR-008). | CRUD de `CatalogItem` ([casos-de-uso.md](../aplicacion/casos-de-uso.md)) | `Atendida` (2026-12-08; verificada: default `nextval`, secuencia en 21464 = `max(id_lista)`, `version` en 1 para las 3048 filas) |

## Propuesta de script — solicitud 2026-12-08

> **Referencial, no ejecutable por el backend.** El microservicio no ejecuta DDL (ADR-003). El DBA valida,
> ajusta a sus estándares (propietarios, ventana de mantenimiento, respaldo) y ejecuta. PostgreSQL 17.

```sql
BEGIN;

-- Bloquea inserciones concurrentes mientras se resincroniza la secuencia (las lecturas siguen permitidas).
LOCK TABLE bytsscom_bytcore.lista IN EXCLUSIVE MODE;

-- (1) Resincronizar la secuencia: el siguiente nextval() devolverá max(id_lista) + 1.
SELECT setval('bytsscom_bytcore.lista_idlista_seq',
              (SELECT max(id_lista) FROM bytsscom_bytcore.lista));

-- (1) Asignar la secuencia como valor por defecto del identificador.
ALTER TABLE bytsscom_bytcore.lista
    ALTER COLUMN id_lista SET DEFAULT nextval('bytsscom_bytcore.lista_idlista_seq');

-- (1) Opcional: vincular la secuencia a la columna (requiere que tabla y secuencia tengan el mismo propietario).
ALTER SEQUENCE bytsscom_bytcore.lista_idlista_seq OWNED BY bytsscom_bytcore.lista.id_lista;

-- (2) Columna de bloqueo optimista. Con DEFAULT constante es un cambio solo de metadatos en PostgreSQL 11+
--     (no reescribe las 3048 filas).
ALTER TABLE bytsscom_bytcore.lista
    ADD COLUMN version BIGINT NOT NULL DEFAULT 1;

COMMENT ON COLUMN bytsscom_bytcore.lista.version IS 'Versión para bloqueo optimista; se incrementa en cada UPDATE.';

COMMIT;
```

**Verificación posterior** (solo lectura):

```sql
SELECT last_value, is_called FROM bytsscom_bytcore.lista_idlista_seq;          -- last_value = max(id_lista), is_called = true
SELECT column_name, column_default, is_nullable
FROM information_schema.columns
WHERE table_schema = 'bytsscom_bytcore' AND table_name = 'lista'
  AND column_name IN ('id_lista', 'version');                                   -- default nextval(...) y version NOT NULL
SELECT count(*) FROM bytsscom_bytcore.lista WHERE version <> 1;                 -- 0
```

**Reversión** (si fuera necesaria; la resincronización de la secuencia no requiere revertirse):

```sql
BEGIN;
ALTER TABLE bytsscom_bytcore.lista DROP COLUMN version;
ALTER TABLE bytsscom_bytcore.lista ALTER COLUMN id_lista DROP DEFAULT;
COMMIT;
```

**Consideraciones para el DBA:**

- **Permisos:** no requiere `GRANT` nuevos; el usuario `bytsscom_bytcore` ya tiene `SELECT`/`INSERT`/`UPDATE` sobre `lista` y `USAGE` sobre la secuencia.
- **Auditoría:** el trigger `tg_lista` (`change_trigger()`) guarda `row_to_json(NEW/OLD)` en `public.tbl_audit_iud`; desde el cambio, esos JSON incluirán la clave `version`.
- **Otros consumidores de `lista`:** procesos que hagan `INSERT` sin `id_lista` empezarán a usar la secuencia (antes fallaban por `NOT NULL`); los que envíen `id_lista` explícito pueden volver a desincronizarla.
- **Bloqueo:** `EXCLUSIVE` impide `INSERT`/`UPDATE`/`DELETE` concurrentes durante la transacción, que dura milisegundos.

## Efecto en el servicio tras la atención (2026-12-08)

- `PUT /v1/catalog-items/{id}` exige la `version` leída; si cambió, responde 409 (`CatalogItemVersionConflictException`). `DELETE` (desactivar) también incrementa `version`.
- Los `UPDATE` del mapper fijan la versión nueva y solo afectan la fila si la almacenada es la anterior (`version - 1`).
- El alta sigue usando `nextval('lista_idlista_seq')` antes del `INSERT`; con la secuencia resincronizada ya no colisiona con ids existentes.

## Hallazgos no bloqueantes (datos heredados)

| Hallazgo | Consecuencia en el servicio |
| :-- | :-- |
| `id_lista_sup` sin clave foránea: 7 referencias colgantes y se usa `0` como "sin superior" | El adaptador lee valores <= 0 como sin superior; el servicio valida existencia del superior al crear/actualizar |
| `embedding_descripcion` no se recalcula al cambiar `desc_lista` | El servicio no lee ni escribe la columna; el embedding puede quedar desactualizado tras un `PUT` |
| 68 pares (`entidad`, `cod_lista`) duplicados | No hay restricción de unicidad; el servicio no valida duplicados |

> **Pendiente:** Evaluar con el DBA los hallazgos no bloqueantes.

## Especificación — solicitud 2026-12-16

> **Reemplazada el 22/12/2026.** Con el estándar del DBA (ADR-030) y el formato `audit-entry.v1` 2.0.0, la auditoría ya no va en `outbox_events` ni cifrada: va a `audit_outbox`, que el DBA crea en cada esquema con `util.pr_create_audit_outbox`. Mientras la base local de la plantilla no tenga `audit_outbox` (con las funciones `util.*` de sus valores por defecto), registrar, actualizar o desactivar un ítem de catálogo responde `500`. Se pide junto con el resto del estándar del DBA en la base local (`row_version`, `public_id`, `entity_id`, `util.set_context`). Esta especificación queda solo como historial.

### 1. Resumen de la Solicitud

- **Microservicio / Contexto:** `service-template` (plantilla de referencia, no es un módulo de SMR).
- **Objetivo funcional:** la plantilla ya implementa la auditoría de ADR-026: cada alta, actualización y desactivación de `CatalogItem`, y cada escritura que falla, guarda un mensaje `audit-entry.v1` cifrado en `outbox_events` del esquema propio, en la misma transacción que el cambio. La tabla no existe en el esquema de la plantilla; **mientras no se cree, registrar, actualizar o desactivar un ítem de catálogo responde `500`** (la escritura y su auditoría se revierten juntas).
- **Alcance:** solo la base local de la plantilla (copia de SmartSIG en Docker). No es una solicitud para producción ni para el SmartSIG real: cada módulo de SMR pide su `outbox_events` en su propio esquema (por ejemplo, M11 en `ssg_documents`).
- **Tipo de requerimiento:** creación de tabla e índice.

En SMR todos los objetos de base de datos van en inglés (`snake_case`, ADR-006), aunque el lineamiento general del DBA pida nombres en español.

### 2. Especificación de Objetos Requeridos

#### A. Tablas o Columnas

**`outbox_events`**, con la misma definición que la pedida para M11 (`document-management/docs/persistencia/solicitudes-dba.md`), para que la plantilla sea la referencia que copian los módulos.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `event_id` | `UUID` | `NOT NULL` | PK | Id del mensaje; en la auditoría, el `auditEntryId` (UUID v7) |
| `aggregate_type` | `VARCHAR(64)` | `NOT NULL` | — | Tipo de agregado (`CatalogItem`, o `WriteRequest` en las escrituras fallidas) |
| `aggregate_id` | `VARCHAR(64)` | `NOT NULL` | — | Id del agregado |
| `exchange` | `VARCHAR(128)` | `NOT NULL` | — | Exchange de destino (`smr.service-template.audit`) |
| `routing_key` | `VARCHAR(128)` | `NOT NULL` | — | Routing key (`audit-entry.v1`) |
| `payload` | `JSONB` | `NOT NULL` | — | Cuerpo del mensaje; los valores cambiados y la IP van cifrados con la clave pública de M0 |
| `headers` | `JSONB` | `NULL` | — | `correlation_id` |
| `status` | `VARCHAR(10)` | `NOT NULL DEFAULT 'PENDING'` | CHECK `IN ('PENDING','PUBLISHED','FAILED')` | Estado del envío |
| `attempts` | `INTEGER` | `NOT NULL DEFAULT 0` | CHECK `>= 0` | Intentos realizados |
| `next_attempt_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Próximo intento |
| `last_error` | `VARCHAR(1000)` | `NULL` | — | Último error técnico resumido, sin datos personales |
| `occurred_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Cuándo se generó |
| `published_at` | `TIMESTAMPTZ` | `NULL` | — | Cuándo lo confirmó el broker |

Índice `ix_outbox_events_pending` sobre `(next_attempt_at) WHERE status = 'PENDING'`, para el sondeo del relay (ADR-011).

### 3. Permisos Requeridos para el Usuario de Aplicación

- `SELECT`, `INSERT`, `UPDATE`, `DELETE` sobre `bytsscom_bytcore.outbox_events` para el usuario de conexión de la plantilla (`INSERT` lo usa hoy; `SELECT`/`UPDATE` el relay y `DELETE` la limpieza de ADR-014, cuando se agreguen).

### 4. Contrato Esperado por el Mapper MyBatis

`OutboxEventMapper.insert`: `INSERT` con columnas explícitas y `CAST(#{payload} AS jsonb)`; estado, intentos y próximo intento por defecto. Lo llaman `OutboxAuditTrail` (en la transacción del cambio, `Propagation.MANDATORY`) y `OutboxFailedWriteAudit` (transacción corta propia, detrás de un bulkhead).

## Propuesta de script — solicitud 2026-12-16

> **Referencial, no ejecutable por el backend.** El microservicio no ejecuta DDL (ADR-003). El DBA valida,
> ajusta a sus estándares (propietarios, ventana de mantenimiento, respaldo) y ejecuta. PostgreSQL 17. Solo en la
> base local de la plantilla.

```sql
BEGIN;

-- Outbox de la plantilla (ADR-011): eventos, tareas y auditoría hacia M0 (ADR-026).
CREATE TABLE IF NOT EXISTS bytsscom_bytcore.outbox_events (
    event_id         UUID           NOT NULL,
    aggregate_type   VARCHAR(64)    NOT NULL,
    aggregate_id     VARCHAR(64)    NOT NULL,
    exchange         VARCHAR(128)   NOT NULL,
    routing_key      VARCHAR(128)   NOT NULL,
    payload          JSONB          NOT NULL,
    headers          JSONB,
    status           VARCHAR(10)    NOT NULL DEFAULT 'PENDING',
    attempts         INTEGER        NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ    NOT NULL DEFAULT now(),
    last_error       VARCHAR(1000),
    occurred_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    published_at     TIMESTAMPTZ,
    CONSTRAINT pk_outbox_events PRIMARY KEY (event_id),
    CONSTRAINT ck_outbox_events_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    CONSTRAINT ck_outbox_events_attempts CHECK (attempts >= 0)
);
COMMENT ON TABLE bytsscom_bytcore.outbox_events IS 'Mensajes a publicar en RabbitMQ, escritos en la transacción del cambio (ADR-011); incluye la auditoría cifrada hacia M0 (ADR-026).';

-- Sondeo del relay.
CREATE INDEX IF NOT EXISTS ix_outbox_events_pending
    ON bytsscom_bytcore.outbox_events (next_attempt_at) WHERE status = 'PENDING';

-- Permisos (solo si el usuario de conexión de la plantilla no es el dueño del esquema).
-- GRANT SELECT, INSERT, UPDATE, DELETE ON bytsscom_bytcore.outbox_events TO <usuario_de_la_plantilla>;

COMMIT;
```

**Verificación posterior** (solo lectura):

```sql
SELECT column_name, data_type, is_nullable, column_default
FROM information_schema.columns
WHERE table_schema = 'bytsscom_bytcore' AND table_name = 'outbox_events'
ORDER BY ordinal_position;                                                     -- 13 columnas
SELECT indexname FROM pg_indexes
WHERE schemaname = 'bytsscom_bytcore' AND tablename = 'outbox_events';         -- pk_outbox_events, ix_outbox_events_pending
```

**Reversión:**

```sql
DROP TABLE IF EXISTS bytsscom_bytcore.outbox_events;
```

**Consideraciones para el DBA:**

- **Sin trigger de auditoría:** no agregar `tg_*`/`change_trigger()` a esta tabla; la auditoría de SMR no usa triggers (ADR-026).
- **Sin consumidores todavía:** la plantilla no tiene el relay (ADR-011) ni RabbitMQ; las filas quedan en `PENDING`. Se pueden borrar a mano en la base local mientras tanto.
- **Bloqueo:** tabla nueva, sin bloqueo sobre objetos existentes.
