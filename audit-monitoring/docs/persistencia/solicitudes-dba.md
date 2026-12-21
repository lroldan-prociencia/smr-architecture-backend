---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: por definir
documentedCommit: sin-commits
updated: 2026-12-16
status: vigente
---

# Solicitudes al DBA — M0 `audit-monitoring`

Registro de especificaciones generadas con `/solicitud-dba`. El backend no ejecuta DDL (ADR-003): el DBA valida, ajusta y ejecuta. Diseño de origen: [ADR-026](../../../docs/adr/ADR-026-esquema-unico-auditoria.md).

| Fecha | Objetos solicitados | Caso de uso | Estado |
| :-- | :-- | :-- | :-- |
| 2026-12-16 | Esquema `ssg_audit`; tabla particionada `audit_entries` (particiones por `occurred_at`, granularidad a definir por el DBA, propuesta anual) con sus índices; tabla `audit_policies`; rol de aplicación de M0 con `SELECT`/`INSERT` en `audit_entries` y DML sin `DELETE` en `audit_policies`; ninguna otra API con acceso al esquema. | Registrar la auditoría que envían todas las APIs por la cola `smr.audit-monitoring.audit-entries`, administrar lo auditado («matricular» y «quitar») y consultar la ventana de monitoreo de la UTI (ADR-026 §3.2, §3.3, §3.6 y §3.8) | `Solicitada` |

## Especificación — solicitud 2026-12-16

> **Nombres en inglés:** en SMR todos los objetos de base de datos (esquemas, tablas, columnas, índices, restricciones) van en inglés `snake_case` (ADR-006), aunque el lineamiento general del DBA pida nombres en español.

### 1. Resumen de la Solicitud

- **Microservicio / Contexto:** M0 `audit-monitoring` (auditoría transversal de SMR).
- **Objetivo funcional:** guardar en un solo lugar la auditoría de todas las APIs de SMR (M01 a M11): los cambios de datos de los agregados auditados (`DATA_CHANGE`, solo los campos cambiados, con valor anterior y nuevo) y las peticiones de escritura que fallaron (`WRITE_REQUEST`). Cada API la envía por RabbitMQ y **solo M0 la inserta y la lee**. Además, guardar qué agregados opcionales están activos («matricular» y «quitar» sin crear triggers ni funciones). Reemplaza el esquema `bytsscom_auditoria` y los triggers de SmartSIG, que no se migran (ADR-020).
- **Tipo de requerimiento:** creación de esquema, tabla particionada con particiones e índices, tabla y permisos.

### 2. Especificación de Objetos Requeridos

#### A. Tablas (`snake_case`)

**`ssg_audit.audit_entries`** — una fila por entrada de auditoría. Solo inserción: nunca se actualiza ni se borra desde la aplicación. Particionada por rango de `occurred_at`.

| Objeto / Tabla | Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- | :-- |
| `audit_entries` | `audit_entry_id` | `UUID` | `NOT NULL` | PK `(audit_entry_id, occurred_at)` | Id de la entrada (UUID v7 generado por la API que la arma; también es el id del mensaje). La PK incluye `occurred_at` porque en una tabla particionada toda clave única incluye la columna de partición; hace de inbox: una nueva entrega del mismo mensaje no se duplica (`ON CONFLICT DO NOTHING`) |
| | `entry_type` | `VARCHAR(20)` | `NOT NULL` | CHECK `IN ('DATA_CHANGE','WRITE_REQUEST')` | Tipo de entrada: cambio de un agregado auditado o petición de escritura que falló |
| | `occurred_at` | `TIMESTAMPTZ` | `NOT NULL` | Columna de partición | Cuándo ocurrió el hecho en la API de origen (UTC) |
| | `recorded_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Cuándo lo guardó M0 (UTC) |
| | `api` | `VARCHAR(64)` | `NOT NULL` | — | API de origen (`contest-submission-evaluation`, `platform-security`, …) |
| | `operation_id` | `VARCHAR(128)` | `NULL` | — | `operationId` del contrato OpenAPI, o el evento o tarea que originó el cambio |
| | `actor_type` | `VARCHAR(10)` | `NOT NULL` | CHECK `IN ('USER','SERVICE','SYSTEM')` | Tipo de actor |
| | `actor_id` | `VARCHAR(128)` | `NOT NULL` | — | Id opaco del actor (`sub` de Cognito, `client_id` del servicio o nombre de la tarea) |
| | `client_id` | `VARCHAR(128)` | `NULL` | — | `client_id` del token con el que se hizo la petición |
| | `on_behalf_of` | `VARCHAR(128)` | `NULL` | — | Persona por la que actúa un servicio (por ejemplo, M08 al completar una tarea humana) |
| | `source_ip` | `INET` | `NULL` | — | IP de origen (de `X-Forwarded-For` del gateway). Es dato personal: solo M0 la lee |
| | `request_path` | `VARCHAR(512)` | `NULL` | — | Ruta de la petición, sin parámetros de consulta |
| | `http_method` | `VARCHAR(10)` | `NULL` | CHECK `IN ('POST','PUT','PATCH','DELETE')` | Método de la petición |
| | `outcome` | `VARCHAR(20)` | `NOT NULL` | CHECK `IN ('SUCCESS','DENIED','NOT_FOUND','INVALID','CONFLICT','ERROR')` | Resultado |
| | `http_status` | `SMALLINT` | `NULL` | CHECK `BETWEEN 100 AND 599` | Código HTTP de la respuesta |
| | `duration_ms` | `INTEGER` | `NULL` | CHECK `>= 0` | Duración de la petición en milisegundos |
| | `aggregate_type` | `VARCHAR(64)` | `NULL` | — | Agregado tocado (`Submission`, `CatalogItem`, …) |
| | `aggregate_id` | `VARCHAR(64)` | `NULL` | — | Id del agregado |
| | `aggregate_version` | `BIGINT` | `NULL` | — | Versión del agregado después del cambio (bloqueo optimista, ADR-008) |
| | `action` | `VARCHAR(32)` | `NULL` | — | Acción de negocio (`CREATE`, `UPDATE`, `DELETE`, `SUBMIT`, `APPROVE`, `REASSIGN`, …) |
| | `changes` | `JSONB` | `NULL` | — | Solo en `DATA_CHANGE`: `[{"field","old","new"}]` con los campos cambiados. Secretos nunca; datos sensibles y cuentas bancarias enmascarados en origen |
| | `details` | `JSONB` | `NULL` | — | Datos propios de cada tipo (por ejemplo, el código de problema de un `422`), sin datos personales |
| | `correlation_id` | `VARCHAR(64)` | `NULL` | — | `X-Correlation-Id`; une la entrada con los logs de CloudWatch |

Reglas de integridad por tipo (CHECK de tabla):

- `DATA_CHANGE` exige `aggregate_type`, `aggregate_id`, `action` y `changes`.
- `WRITE_REQUEST` exige `http_method` y `http_status`, y no lleva `changes`.

**Particiones:** por rango de `occurred_at`. La granularidad la decide el DBA con la data histórica de SmartSIG; en la reunión del 16/12/2026 se prefirió **anual** porque las consultas se hacen por año. El script propone 2026, 2027 y 2028. **Sin partición `DEFAULT`**: si falta la partición del periodo, la inserción falla, el mensaje vuelve a la cola de reintentos de M0 y se dispara la alarma «falta la partición siguiente» (ADR-026 §3.7); no se pierde ninguna entrada. El DBA crea la partición siguiente con anticipación y archiva las antiguas (al menos 2 años consultables, art. 46.3 del D.S. 016-2024-JUS; plazo total por confirmar con PROCIENCIA).

**Índices** (según los filtros de la UTI: usuario, año y API; toda consulta lleva un rango de fechas):

| Índice | Columnas | Uso |
| :-- | :-- | :-- |
| `ix_audit_entries_actor_occurred_at` | `(actor_id, occurred_at)` | Qué hizo una persona en un periodo |
| `ix_audit_entries_api_occurred_at` | `(api, occurred_at)` | Actividad de una API en un periodo |
| `ix_audit_entries_aggregate` | `(aggregate_type, aggregate_id, occurred_at)` | Historial de un agregado |
| `ix_audit_entries_correlation_id` | `(correlation_id)` | Todas las entradas de una operación |

**`ssg_audit.audit_policies`** — qué agregados auditables existen por API y si los opcionales están activos. La pantalla de «matricular» y «quitar» de M0 la modifica; M0 la llena sola al recibir el primer cambio de un agregado nuevo.

| Objeto / Tabla | Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- | :-- |
| `audit_policies` | `api` | `VARCHAR(64)` | `NOT NULL` | PK `(api, aggregate_type)` | API dueña del agregado |
| | `aggregate_type` | `VARCHAR(64)` | `NOT NULL` | PK | Agregado auditable |
| | `audit_class` | `VARCHAR(10)` | `NOT NULL` | CHECK `IN ('MANDATORY','OPTIONAL')` | Obligatorio (no se puede quitar) u opcional |
| | `default_active` | `BOOLEAN` | `NOT NULL` | — | Estado por defecto declarado por la API |
| | `active` | `BOOLEAN` | `NOT NULL` | CHECK `audit_class = 'OPTIONAL' OR active` | Si se guarda hoy; un obligatorio siempre está activo |
| | `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Cuándo se registró el agregado |
| | `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Último cambio de la política |
| | `updated_by` | `VARCHAR(128)` | `NULL` | — | Id opaco (`sub`) de quien cambió la política por última vez |
| | `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista (ADR-008) |

Cada cambio de política lo inserta M0 también como `DATA_CHANGE` en `audit_entries`, en la misma transacción: no hace falta otra tabla de historial.

#### B. Vistas de Lectura

No se requieren.

#### C. Procedimientos Almacenados o Funciones

No se requieren. **Sin triggers** (ADR-026): la auditoría se arma en el backend.

### 3. Permisos Requeridos

Principio de mínimo privilegio. Nombre del rol propuesto: `svc_m00_audit` (el DBA lo ajusta a su convención).

| Rol | Permisos |
| :-- | :-- |
| Rol de aplicación de M0 | `USAGE` en `ssg_audit`; `SELECT`, `INSERT` en `ssg_audit.audit_entries` (sin `UPDATE` ni `DELETE`); `SELECT`, `INSERT`, `UPDATE` en `ssg_audit.audit_policies` (sin `DELETE`) |
| Rol de aplicación de cualquier otra API | **Ninguno** sobre `ssg_audit` |
| DBA | Crea, archiva y desprende particiones; nadie más borra registros de auditoría |

M0 no tiene `outbox_events`, `inbox_events`, `idempotency_keys` ni `shedlock`: no publica eventos, la PK de `audit_entries` hace de inbox y la política se cambia con `PUT` (idempotente por naturaleza).

### 4. Contrato Esperado por el Mapper MyBatis

- **Inserción** (consumidor de la cola): `INSERT INTO ssg_audit.audit_entries (...) VALUES (#{...}) ON CONFLICT (audit_entry_id, occurred_at) DO NOTHING`, con columnas explícitas; `changes` y `details` como `jsonb` con un `TypeHandler`. Un mensaje por transacción, ack después del commit.
- **Ventana de monitoreo** (`GET /v1/audit-entries`): `SELECT` con columnas explícitas, `occurred_at BETWEEN #{from} AND #{to}` siempre presente (lee solo las particiones necesarias) y filtros opcionales por `entry_type`, `actor_id`, `api`, `aggregate_type`/`aggregate_id` y `correlation_id`, paginado por `(occurred_at, audit_entry_id)`.
- **Política:** `INSERT … ON CONFLICT (api, aggregate_type) DO NOTHING` al llegar un agregado nuevo; `UPDATE … SET active = #{active}, version = version + 1 … WHERE api = #{api} AND aggregate_type = #{aggregateType} AND version = #{expectedVersion}` desde la pantalla (`409` si no afecta filas); `SELECT` completo con caché en memoria de 30 s.

### 5. Propuesta de Script (referencial, la ejecuta el DBA)

> _Referencial, no ejecutable por el backend. El DBA valida, ajusta a sus estándares (propietarios, ventana de mantenimiento, respaldo) y ejecuta._ PostgreSQL 17. Objetos nuevos: no hay datos ni consumidores previos.

```sql
BEGIN;

-- 1. Esquema exclusivo de M0. Ninguna otra API recibe permisos sobre él.
CREATE SCHEMA IF NOT EXISTS ssg_audit;
COMMENT ON SCHEMA ssg_audit IS
  'Auditoría de SMR (ADR-026). Único dueño: M0 audit-monitoring. Las demás APIs no tienen acceso.';

-- 2. Entradas de auditoría, particionadas por fecha del hecho.
CREATE TABLE IF NOT EXISTS ssg_audit.audit_entries (
    audit_entry_id     UUID          NOT NULL,
    entry_type         VARCHAR(20)   NOT NULL,
    occurred_at        TIMESTAMPTZ   NOT NULL,
    recorded_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    api                VARCHAR(64)   NOT NULL,
    operation_id       VARCHAR(128),
    actor_type         VARCHAR(10)   NOT NULL,
    actor_id           VARCHAR(128)  NOT NULL,
    client_id          VARCHAR(128),
    on_behalf_of       VARCHAR(128),
    source_ip          INET,
    request_path       VARCHAR(512),
    http_method        VARCHAR(10),
    outcome            VARCHAR(20)   NOT NULL,
    http_status        SMALLINT,
    duration_ms        INTEGER,
    aggregate_type     VARCHAR(64),
    aggregate_id       VARCHAR(64),
    aggregate_version  BIGINT,
    action             VARCHAR(32),
    changes            JSONB,
    details            JSONB,
    correlation_id     VARCHAR(64),
    CONSTRAINT pk_audit_entries PRIMARY KEY (audit_entry_id, occurred_at),
    CONSTRAINT ck_audit_entries_entry_type CHECK (entry_type IN ('DATA_CHANGE', 'WRITE_REQUEST')),
    CONSTRAINT ck_audit_entries_actor_type CHECK (actor_type IN ('USER', 'SERVICE', 'SYSTEM')),
    CONSTRAINT ck_audit_entries_outcome CHECK (outcome IN ('SUCCESS', 'DENIED', 'NOT_FOUND', 'INVALID', 'CONFLICT', 'ERROR')),
    CONSTRAINT ck_audit_entries_http_method CHECK (http_method IS NULL OR http_method IN ('POST', 'PUT', 'PATCH', 'DELETE')),
    CONSTRAINT ck_audit_entries_http_status CHECK (http_status IS NULL OR http_status BETWEEN 100 AND 599),
    CONSTRAINT ck_audit_entries_duration CHECK (duration_ms IS NULL OR duration_ms >= 0),
    CONSTRAINT ck_audit_entries_data_change CHECK (
        entry_type <> 'DATA_CHANGE'
        OR (aggregate_type IS NOT NULL AND aggregate_id IS NOT NULL AND action IS NOT NULL AND changes IS NOT NULL)),
    CONSTRAINT ck_audit_entries_write_request CHECK (
        entry_type <> 'WRITE_REQUEST'
        OR (http_method IS NOT NULL AND http_status IS NOT NULL AND changes IS NULL))
) PARTITION BY RANGE (occurred_at);

COMMENT ON TABLE ssg_audit.audit_entries IS
  'Entradas de auditoría de todas las APIs: cambios de agregados auditados (DATA_CHANGE) y escrituras fallidas (WRITE_REQUEST). Solo inserción.';
COMMENT ON COLUMN ssg_audit.audit_entries.audit_entry_id IS 'UUID v7 generado por la API de origen; id del mensaje. Con occurred_at evita duplicados.';
COMMENT ON COLUMN ssg_audit.audit_entries.entry_type IS 'DATA_CHANGE o WRITE_REQUEST.';
COMMENT ON COLUMN ssg_audit.audit_entries.occurred_at IS 'Cuándo ocurrió en la API de origen (UTC). Columna de partición.';
COMMENT ON COLUMN ssg_audit.audit_entries.recorded_at IS 'Cuándo lo guardó M0 (UTC).';
COMMENT ON COLUMN ssg_audit.audit_entries.api IS 'API de origen.';
COMMENT ON COLUMN ssg_audit.audit_entries.operation_id IS 'operationId del contrato, o evento o tarea que originó el cambio.';
COMMENT ON COLUMN ssg_audit.audit_entries.actor_type IS 'USER, SERVICE o SYSTEM.';
COMMENT ON COLUMN ssg_audit.audit_entries.actor_id IS 'Id opaco del actor (sub, client_id o nombre de la tarea).';
COMMENT ON COLUMN ssg_audit.audit_entries.client_id IS 'client_id del token de la petición.';
COMMENT ON COLUMN ssg_audit.audit_entries.on_behalf_of IS 'Persona por la que actúa un servicio.';
COMMENT ON COLUMN ssg_audit.audit_entries.source_ip IS 'IP de origen (dato personal; solo M0 la lee).';
COMMENT ON COLUMN ssg_audit.audit_entries.request_path IS 'Ruta de la petición sin parámetros de consulta.';
COMMENT ON COLUMN ssg_audit.audit_entries.http_method IS 'Método HTTP de la escritura.';
COMMENT ON COLUMN ssg_audit.audit_entries.outcome IS 'Resultado: SUCCESS, DENIED, NOT_FOUND, INVALID, CONFLICT o ERROR.';
COMMENT ON COLUMN ssg_audit.audit_entries.http_status IS 'Código HTTP de la respuesta.';
COMMENT ON COLUMN ssg_audit.audit_entries.duration_ms IS 'Duración de la petición en milisegundos.';
COMMENT ON COLUMN ssg_audit.audit_entries.aggregate_type IS 'Agregado tocado.';
COMMENT ON COLUMN ssg_audit.audit_entries.aggregate_id IS 'Id del agregado.';
COMMENT ON COLUMN ssg_audit.audit_entries.aggregate_version IS 'Versión del agregado después del cambio.';
COMMENT ON COLUMN ssg_audit.audit_entries.action IS 'Acción de negocio (CREATE, UPDATE, DELETE, SUBMIT, APPROVE, REASSIGN, ...).';
COMMENT ON COLUMN ssg_audit.audit_entries.changes IS 'Campos cambiados [{field, old, new}]; secretos nunca, sensibles enmascarados.';
COMMENT ON COLUMN ssg_audit.audit_entries.details IS 'Datos propios del tipo de entrada, sin datos personales.';
COMMENT ON COLUMN ssg_audit.audit_entries.correlation_id IS 'X-Correlation-Id; une con los logs de CloudWatch.';

-- 3. Particiones (propuesta anual; el DBA define la granularidad). Sin partición DEFAULT a propósito.
CREATE TABLE IF NOT EXISTS ssg_audit.audit_entries_2026 PARTITION OF ssg_audit.audit_entries
    FOR VALUES FROM ('2026-01-01 00:00:00+00') TO ('2027-01-01 00:00:00+00');
CREATE TABLE IF NOT EXISTS ssg_audit.audit_entries_2027 PARTITION OF ssg_audit.audit_entries
    FOR VALUES FROM ('2027-01-01 00:00:00+00') TO ('2028-01-01 00:00:00+00');
CREATE TABLE IF NOT EXISTS ssg_audit.audit_entries_2028 PARTITION OF ssg_audit.audit_entries
    FOR VALUES FROM ('2028-01-01 00:00:00+00') TO ('2029-01-01 00:00:00+00');

-- 4. Índices en la tabla padre (se crean en cada partición).
CREATE INDEX IF NOT EXISTS ix_audit_entries_actor_occurred_at
    ON ssg_audit.audit_entries (actor_id, occurred_at);
CREATE INDEX IF NOT EXISTS ix_audit_entries_api_occurred_at
    ON ssg_audit.audit_entries (api, occurred_at);
CREATE INDEX IF NOT EXISTS ix_audit_entries_aggregate
    ON ssg_audit.audit_entries (aggregate_type, aggregate_id, occurred_at);
CREATE INDEX IF NOT EXISTS ix_audit_entries_correlation_id
    ON ssg_audit.audit_entries (correlation_id);

-- 5. Política de lo auditado («matricular» y «quitar»).
CREATE TABLE IF NOT EXISTS ssg_audit.audit_policies (
    api             VARCHAR(64)   NOT NULL,
    aggregate_type  VARCHAR(64)   NOT NULL,
    audit_class     VARCHAR(10)   NOT NULL,
    default_active  BOOLEAN       NOT NULL,
    active          BOOLEAN       NOT NULL,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_by      VARCHAR(128),
    version         BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_audit_policies PRIMARY KEY (api, aggregate_type),
    CONSTRAINT ck_audit_policies_audit_class CHECK (audit_class IN ('MANDATORY', 'OPTIONAL')),
    CONSTRAINT ck_audit_policies_mandatory_active CHECK (audit_class = 'OPTIONAL' OR active)
);

COMMENT ON TABLE ssg_audit.audit_policies IS
  'Agregados auditables por API y estado de los opcionales. La modifica la pantalla de M0; sus cambios quedan en audit_entries.';
COMMENT ON COLUMN ssg_audit.audit_policies.api IS 'API dueña del agregado.';
COMMENT ON COLUMN ssg_audit.audit_policies.aggregate_type IS 'Agregado auditable.';
COMMENT ON COLUMN ssg_audit.audit_policies.audit_class IS 'MANDATORY (no se puede quitar) u OPTIONAL.';
COMMENT ON COLUMN ssg_audit.audit_policies.default_active IS 'Estado por defecto declarado por la API.';
COMMENT ON COLUMN ssg_audit.audit_policies.active IS 'Si se guarda hoy; un obligatorio siempre está activo.';
COMMENT ON COLUMN ssg_audit.audit_policies.updated_by IS 'Id opaco de quien cambió la política por última vez.';
COMMENT ON COLUMN ssg_audit.audit_policies.version IS 'Bloqueo optimista (ADR-008).';

-- 6. Permisos mínimos del rol de aplicación de M0 (crear el rol si no existe, con la convención del DBA).
REVOKE ALL ON SCHEMA ssg_audit FROM PUBLIC;
GRANT USAGE ON SCHEMA ssg_audit TO svc_m00_audit;
GRANT SELECT, INSERT ON ssg_audit.audit_entries TO svc_m00_audit;
GRANT SELECT, INSERT, UPDATE ON ssg_audit.audit_policies TO svc_m00_audit;

COMMIT;
```

**Verificación posterior (solo lectura):**

```sql
-- Particiones y sus rangos.
SELECT c.relname, pg_get_expr(c.relpartbound, c.oid) AS bounds
FROM pg_inherits i
JOIN pg_class c ON c.oid = i.inhrelid
WHERE i.inhparent = 'ssg_audit.audit_entries'::regclass
ORDER BY c.relname;

-- Índices creados en el padre.
SELECT indexname FROM pg_indexes
WHERE schemaname = 'ssg_audit' AND tablename = 'audit_entries';

-- Permisos: solo el rol de M0 debe aparecer.
SELECT grantee, table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'ssg_audit'
ORDER BY grantee, table_name, privilege_type;

-- Ningún rol de otra API puede usar el esquema (ejemplo con el rol de M01; repetir por API).
SELECT has_schema_privilege('svc_m01_security', 'ssg_audit', 'USAGE') AS should_be_false;
```

**Reversión** (solo mientras el esquema no tenga entradas reales; con datos de auditoría no se revierte, se corrige con un cambio nuevo):

```sql
BEGIN;
DROP TABLE IF EXISTS ssg_audit.audit_policies;
DROP TABLE IF EXISTS ssg_audit.audit_entries;  -- borra también sus particiones
DROP SCHEMA IF EXISTS ssg_audit;
COMMIT;
```

**Consideraciones:**

- **Permisos:** ningún `GRANT` a los roles de las demás APIs; las APIs envían por RabbitMQ (exchange `smr.<api>.audit`) y no tocan este esquema. Los permisos de RabbitMQ los configura infraestructura (ADR-026 §3.3).
- **Particiones:** crear la siguiente antes de que empiece su periodo (por ejemplo, la de 2029 durante 2028); la alarma de CloudWatch avisa si falta. Archivar o desprender (`DETACH PARTITION`) las que superen el plazo de retención acordado con PROCIENCIA.
- **pgAudit:** si infraestructura y el DBA lo activan, registra las sentencias de las personas conectadas directo a la base; va a CloudWatch, no a esta tabla (ADR-026 §3.7).
- **Bloqueos:** objetos nuevos, sin datos ni consumidores; no hay tiempo de bloqueo relevante.
- **Volumen:** una fila por cambio de agregado auditado y por escritura fallida de todas las APIs; las escrituras exitosas sin cambio auditado y las lecturas no llegan aquí (van a CloudWatch).
