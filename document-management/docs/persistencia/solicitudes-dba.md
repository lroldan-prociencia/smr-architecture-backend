---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: por definir
documentedCommit: sin-commits
updated: 2026-12-17
status: vigente
---

# Solicitudes al DBA — M11 `document-management`

Registro de especificaciones generadas con `/solicitud-dba`. El backend no ejecuta DDL (ADR-003): el DBA valida, ajusta y ejecuta. Diseño de origen: [ADR-028](../../../docs/adr/ADR-028-documentos-api-propia.md), que traspasa sin cambios [ADR-025](../../../docs/adr/ADR-025-almacenamiento-archivos.md) (archivos) y [ADR-018](../../../docs/adr/ADR-018-firma-digital-firma-peru.md) (firma con FIRMA PERÚ).

| Fecha | Objetos solicitados | Caso de uso | Estado |
| :-- | :-- | :-- | :-- |
| 2026-12-16 | Esquema `ssg_documents`; tablas de negocio `document_types`, `document_type_access_roles`, `documents`, `document_versions`, `document_links`, `signature_requests` y `signature_tokens`; tablas técnicas `idempotency_keys` (ADR-009), `outbox_events` (ADR-011) e `inbox_events` (ADR-010, ADR-014); índices y rol de aplicación de M11. | Subida con URL prefirmada, validación y descarga de documentos (ADR-025); enlaces entre agregados sin copiar archivos (ADR-028 §3.5, antes `file_link`); firma digital con FIRMA PERÚ (ADR-018); publicación de eventos, tareas y auditoría por outbox (ADR-011, ADR-026) | `Solicitada` (revisada el 2026-12-17, antes de entregarla: un documento es un archivo, no una carpeta, y se agrega `document_links`) |

## Especificación — solicitud 2026-12-16

> **Nombres en inglés:** en SMR todos los objetos de base de datos (esquemas, tablas, columnas, índices, restricciones) van en inglés `snake_case` (ADR-006), aunque el lineamiento general del DBA pida nombres en español.

### 1. Resumen de la Solicitud

- **Microservicio / Contexto:** M11 `document-management` (documentos de SMR, separado de M01 por ADR-028).
- **Objetivo funcional:** guardar los metadatos de los documentos y sus versiones (los binarios van en S3 privado, nunca en la base ni en EFS), los tipos de documento con su tamaño máximo y tipos permitidos, y las solicitudes de firma digital con sus tokens de un solo uso. Además, los enlaces que muestran un documento en otro agregado sin copiarlo. Reemplaza `file_header` (carpeta), `file_version` (archivo), `file_link` (enlace) y `file_type` de SmartSIG, cuyos metadatos se migran aquí (ADR-020 §3.5, ajustado por ADR-025 y ADR-028).
- **Tipo de requerimiento:** creación de esquema, tablas, índices y permisos.

### 2. Especificación de Objetos Requeridos

Ids nuevos en `UUID` generados por la aplicación (UUID v7). Los estados van como `VARCHAR` con `CHECK` sobre los valores del `enum` del dominio. Todos los agregados llevan `version` para bloqueo optimista (ADR-008).

#### A. Tablas (`snake_case`)

**`document_types`** — tipo de documento: fija el tamaño máximo y los tipos de contenido permitidos (SmartSIG: `file_type`).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `document_type_id` | `UUID` | `NOT NULL` | PK | Id del tipo |
| `code` | `VARCHAR(64)` | `NOT NULL` | UK | Código estable del tipo (ej. `SUBMISSION_ATTACHMENT`) |
| `name` | `VARCHAR(200)` | `NOT NULL` | — | Nombre en español |
| `max_size_bytes` | `BIGINT` | `NOT NULL DEFAULT 31457280` | CHECK `> 0 AND <= 104857600` | Tamaño máximo: 30 MB por defecto, hasta 100 MB |
| `allowed_content_types` | `TEXT[]` | `NOT NULL DEFAULT '{application/pdf}'` | CHECK no vacío | Tipos de contenido permitidos (PDF por defecto) |
| `active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | — | Si se pueden crear documentos de este tipo |
| `legacy_id` | `BIGINT` | `NULL` | UK | Id de `file_type` en SmartSIG (migración) |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas de registro y cambio |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`document_type_access_roles`** — grupos de Cognito (`smr-<role>`, ADR-015) que pueden ver los documentos de un tipo cuando el documento no tiene API dueña que decida (ADR-025 §3.5; SmartSIG: `file_type_access_role`).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `document_type_id` | `UUID` | `NOT NULL` | PK `(document_type_id, role_group)`; FK → `document_types` | Tipo de documento |
| `role_group` | `VARCHAR(64)` | `NOT NULL` | PK | Grupo de Cognito (`smr-<role>`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Registro |

**`documents`** — documento: un archivo con sus versiones, su dueño y su visibilidad (ADR-028 §3.5). En SmartSIG, cada `file_version` sin `id_file_prev`; la carpeta (`file_header`) la reemplaza el dueño.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `document_id` | `UUID` | `NOT NULL` | PK | Id del documento (el que guardan las demás APIs) |
| `document_type_id` | `UUID` | `NOT NULL` | FK → `document_types` | Tipo |
| `owner_api` | `VARCHAR(64)` | `NULL` | CHECK los tres campos de dueño juntos | API dueña (ej. `contest-submission-evaluation`, `platform-security`); decide quién lo ve (ADR-025 §3.6) |
| `owner_type` | `VARCHAR(64)` | `NULL` | ídem | Agregado dueño (ej. `Submission`) |
| `owner_id` | `VARCHAR(64)` | `NULL` | ídem | Id del agregado dueño |
| `visibility` | `VARCHAR(10)` | `NOT NULL DEFAULT 'PRIVATE'` | CHECK `IN ('PRIVATE','PUBLIC')` | Solo `PUBLIC` se abre sin sesión |
| `expires_at` | `TIMESTAMPTZ` | `NULL` | — | Vencimiento de documentos temporales (ZIP de descarga masiva) |
| `legacy_folder_id` | `BIGINT` | `NULL` | — (varios documentos por carpeta) | `id_fileheader` de SmartSIG: carpeta de origen, para que los módulos traduzcan sus referencias en la migración |
| `created_by` | `VARCHAR(128)` | `NOT NULL` | — | Id opaco de quien lo creó (`sub` o `client_id`) |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`document_versions`** — versión inmutable de un documento: una corrección es una versión nueva (SmartSIG: `file_version`; en los migrados casi siempre es la única versión de su documento).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `document_version_id` | `UUID` | `NOT NULL` | PK | Id de la versión |
| `document_id` | `UUID` | `NOT NULL` | FK → `documents`; UK con `version_number` | Documento |
| `version_number` | `INTEGER` | `NOT NULL` | CHECK `> 0` | Número correlativo dentro del documento |
| `status` | `VARCHAR(20)` | `NOT NULL` | CHECK `IN ('PENDING_UPLOAD','SCANNING','AVAILABLE','REJECTED','DELETED')` | Estado (`DocumentVersionStatus`) |
| `original_file_name` | `VARCHAR(255)` | `NOT NULL` | — | Nombre original del archivo (solo para la descarga; nunca en eventos ni logs) |
| `declared_content_type` | `VARCHAR(127)` | `NOT NULL` | — | Tipo declarado al pedir la subida (firmado en la URL) |
| `detected_content_type` | `VARCHAR(127)` | `NULL` | — | Tipo detectado por el contenido al validar |
| `declared_size_bytes` | `BIGINT` | `NOT NULL` | CHECK `> 0` | Tamaño declarado (firmado en la URL) |
| `size_bytes` | `BIGINT` | `NULL` | CHECK `> 0` | Tamaño real tras validar |
| `sha256` | `CHAR(64)` | `NULL` | — | Hash SHA-256 en hexadecimal, al quedar `AVAILABLE` |
| `object_key` | `VARCHAR(1024)` | `NOT NULL` | UK | Clave del objeto en S3 (`documents/<documentId>/<documentVersionId>` o `legacy/<ruta>/<id_file>.<ext>`) |
| `source_version_id` | `UUID` | `NULL` | FK → `document_versions` | Versión de origen de una versión firmada (ADR-018 §3.5) |
| `rejection_reason` | `VARCHAR(64)` | `NULL` | CHECK obligatorio si `REJECTED` | Motivo tipado del rechazo (tamaño, tipo, malware, no confirmada) |
| `legacy_id` | `BIGINT` | `NULL` | UK | `id_file` de SmartSIG (los históricos quedan `AVAILABLE` con esta marca) |
| `legacy_signed` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | — | Versión firmada en SmartSIG (título « [F]»), migrada sin `SignatureRequest` |
| `uploaded_by` | `VARCHAR(128)` | `NOT NULL` | — | Id opaco de quien subió la versión (`sub` o `client_id`; en los históricos, el `PersonId` traducido de `id_persona`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Cuándo se pidió la subida |
| `status_changed_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Último cambio de estado |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`document_links`** — enlace de una versión de un documento a otro agregado (el destino), sin copiar el binario ni cambiar el dueño (`DocumentLink`, ADR-028 §3.5; SmartSIG: `file_link`). Es una foto: apunta a una versión concreta.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `document_link_id` | `UUID` | `NOT NULL` | PK | Id del enlace (la descarga por enlace lo usa para saber a qué API preguntar) |
| `document_version_id` | `UUID` | `NOT NULL` | FK → `document_versions`; UK con el destino | Versión enlazada |
| `target_api` | `VARCHAR(64)` | `NOT NULL` | UK | API destino; decide quién ve el documento por este enlace |
| `target_type` | `VARCHAR(64)` | `NOT NULL` | UK | Agregado destino (ej. `Project`) |
| `target_id` | `VARCHAR(64)` | `NOT NULL` | UK | Id del agregado destino |
| `display_document_type_id` | `UUID` | `NULL` | FK → `document_types` | Tipo con que se muestra en el destino, si es distinto del original (SmartSIG: `file_link.id_filetype`) |
| `legacy_folder_id` | `BIGINT` | `NULL` | — | `id_fileheader` de la carpeta destino en SmartSIG (migración) |
| `created_by` | `VARCHAR(128)` | `NOT NULL` | — | Id opaco de quien lo creó (`sub` o `client_id`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Creación |

**`signature_requests`** — solicitud de firma digital de una versión cerrada (`SignatureRequest`, ADR-018 §3.1). El DNI del firmante **no** se guarda: se pide a M01 al iniciar la firma.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `signature_request_id` | `UUID` | `NOT NULL` | PK | Id de la solicitud |
| `document_id` | `UUID` | `NOT NULL` | FK → `documents` | Documento |
| `document_version_id` | `UUID` | `NOT NULL` | FK → `document_versions` | Versión exacta a firmar |
| `document_sha256` | `CHAR(64)` | `NOT NULL` | — | Hash de la versión al crear la solicitud |
| `signer_person_id` | `UUID` | `NOT NULL` | — | `PersonId` del firmante esperado (M01) |
| `signature_format` | `VARCHAR(10)` | `NOT NULL DEFAULT 'PADES'` | CHECK `IN ('PADES')` | Formato de firma |
| `signature_level` | `CHAR(1)` | `NOT NULL DEFAULT 'B'` | CHECK `IN ('B','T')` | Nivel (`T` cuando haya TSA) |
| `signature_reason` | `VARCHAR(255)` | `NULL` | — | Motivo de la firma |
| `signer_role` | `VARCHAR(100)` | `NULL` | — | Rol del firmante que se muestra en la firma |
| `visible_signature` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | — | Firma visible o invisible |
| `stamp_page` | `INTEGER` | `NULL` | CHECK `> 0` | Página del sello (firma visible) |
| `stamp_position_x`, `stamp_position_y` | `INTEGER` | `NULL` | CHECK `>= 0` | Posición del sello |
| `certification_signature` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | — | Firma de certificación (solo la última de una secuencia) |
| `origin_api`, `origin_type`, `origin_id` | `VARCHAR(64)` | `NOT NULL` | — | API, agregado e id que pidió la firma (ej. `expenditure-execution`, `BudgetCertification`) |
| `status` | `VARCHAR(20)` | `NOT NULL DEFAULT 'PENDING'` | CHECK `IN ('PENDING','IN_PROGRESS','SIGNED','REJECTED','CANCELLED','EXPIRED')` | Estado (`SignatureRequestStatus`) |
| `failure_reason` | `VARCHAR(64)` | `NULL` | — | Código del motivo de `REJECTED`, `CANCELLED` o `EXPIRED` |
| `signed_version_id` | `UUID` | `NULL` | FK → `document_versions`; CHECK obligatorio si `SIGNED` | Versión firmada resultante |
| `requested_by` | `VARCHAR(128)` | `NOT NULL` | — | Id opaco de quien la pidió (`sub` o `client_id`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Creación |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | CHECK `> created_at` | Vencimiento |
| `signed_at` | `TIMESTAMPTZ` | `NULL` | — | Cuándo se firmó |
| `status_changed_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Último cambio de estado |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`signature_tokens`** — tokens de la sesión de firma (`param_token`, `downloadToken`, `uploadToken`; ADR-018 §3.3). **Solo se guarda el hash SHA-256**, nunca el token.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `token_hash` | `CHAR(64)` | `NOT NULL` | PK | SHA-256 del token en hexadecimal |
| `signature_request_id` | `UUID` | `NOT NULL` | FK → `signature_requests` | Solicitud a la que pertenece |
| `token_type` | `VARCHAR(10)` | `NOT NULL` | CHECK `IN ('PARAM','DOWNLOAD','UPLOAD')` | Tipo de token |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | — | Vigencia (tope 10 minutos, nunca mayor que la solicitud) |
| `consumed_at` | `TIMESTAMPTZ` | `NULL` | — | Cuándo se usó (`PARAM` y `UPLOAD` son de un solo uso) |
| `revoked_at` | `TIMESTAMPTZ` | `NULL` | — | Anulado por emitir uno nuevo (`start` repetido) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Emisión |

**`idempotency_keys`** — claves `Idempotency-Key` de los `POST` críticos (pedir espacio de subida, crear solicitud de firma), en la misma transacción que el cambio (ADR-009).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `requester_id` | `VARCHAR(128)` | `NOT NULL` | PK `(requester_id, operation, idempotency_key)` | Usuario o cliente que envió la clave (una clave de uno no afecta a otro) |
| `operation` | `VARCHAR(128)` | `NOT NULL` | PK | `operationId` |
| `idempotency_key` | `VARCHAR(255)` | `NOT NULL` | PK | Clave recibida |
| `request_hash` | `CHAR(64)` | `NOT NULL` | — | SHA-256 del cuerpo normalizado (otro contenido → `422`) |
| `status` | `VARCHAR(12)` | `NOT NULL` | CHECK `IN ('IN_PROGRESS','COMPLETED')` | En curso (`409`) o completada (respuesta guardada) |
| `response_status` | `SMALLINT` | `NULL` | — | Código HTTP de la respuesta |
| `response_resource_id` | `VARCHAR(64)` | `NULL` | — | Id del recurso creado |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Registro |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | — | Vencimiento (limpieza en lotes, ADR-012 nivel 1) |

**`outbox_events`** — mensajes a publicar en la misma transacción del cambio (ADR-011): eventos (`smr.document-management.events`), tareas de validación (`smr.document-management.tasks`) y auditoría hacia M0 (`smr.document-management.audit`, ADR-026).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `event_id` | `UUID` | `NOT NULL` | PK | Id del mensaje (`message_id` AMQP) |
| `aggregate_type` | `VARCHAR(64)` | `NOT NULL` | — | Tipo de agregado |
| `aggregate_id` | `VARCHAR(64)` | `NOT NULL` | — | Id del agregado |
| `exchange` | `VARCHAR(128)` | `NOT NULL` | — | Exchange de destino |
| `routing_key` | `VARCHAR(128)` | `NOT NULL` | — | Routing key (`<aggregate>.<event>.v<N>`) |
| `payload` | `JSONB` | `NOT NULL` | — | Cuerpo: ids opacos, sin datos personales (la auditoría va cifrada) |
| `headers` | `JSONB` | `NULL` | — | `correlation_id` y contexto de traza |
| `status` | `VARCHAR(10)` | `NOT NULL DEFAULT 'PENDING'` | CHECK `IN ('PENDING','PUBLISHED','FAILED')` | Estado del envío |
| `attempts` | `INTEGER` | `NOT NULL DEFAULT 0` | CHECK `>= 0` | Intentos realizados |
| `next_attempt_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Próximo intento |
| `last_error` | `VARCHAR(1000)` | `NULL` | — | Último error técnico resumido, sin datos personales |
| `occurred_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Cuándo se generó |
| `published_at` | `TIMESTAMPTZ` | `NULL` | — | Cuándo lo confirmó el broker |

**`inbox_events`** — mensajes ya procesados por cada consumidor de M11 (por ejemplo, la cola de validación), para descartar duplicados (ADR-010, ADR-014). No guarda el cuerpo.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `consumer` | `VARCHAR(128)` | `NOT NULL` | PK `(consumer, event_id)` | Cola o consumidor |
| `event_id` | `UUID` | `NOT NULL` | PK | Id del mensaje |
| `event_type` | `VARCHAR(128)` | `NOT NULL` | — | Tipo de mensaje |
| `processed_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Cuándo se procesó |

**Índices** (además de PK, UK y FK):

| Índice | Tabla y columnas | Uso |
| :-- | :-- | :-- |
| `ix_documents_owner` | `documents (owner_api, owner_type, owner_id)` | Documentos de un agregado |
| `ix_documents_expires_at` | `documents (expires_at) WHERE expires_at IS NOT NULL` | Limpieza de temporales |
| `ix_documents_document_type_id` | `documents (document_type_id)` | FK |
| `ix_documents_legacy_folder_id` | `documents (legacy_folder_id) WHERE legacy_folder_id IS NOT NULL` | Traducir una carpeta de SmartSIG a sus documentos |
| `ix_document_links_target` | `document_links (target_api, target_type, target_id)` | Documentos enlazados a un agregado |
| `ix_document_versions_document_status` | `document_versions (document_id, status, version_number DESC)` | Última versión `AVAILABLE` |
| `ix_document_versions_pending_upload` | `document_versions (created_at) WHERE status = 'PENDING_UPLOAD'` | Rechazo de subidas no confirmadas a las 24 h |
| `ix_document_versions_source_version_id` | `document_versions (source_version_id) WHERE source_version_id IS NOT NULL` | Versiones firmadas de una versión |
| `ix_signature_requests_open_expires_at` | `signature_requests (expires_at) WHERE status IN ('PENDING','IN_PROGRESS')` | Expiración |
| `ix_signature_requests_version_signer` | `signature_requests (document_version_id, signer_person_id)` | Anular la solicitud anterior de la misma versión y firmante |
| `ix_signature_requests_signer` | `signature_requests (signer_person_id, status)` | Solicitudes de un firmante |
| `ix_signature_requests_origin` | `signature_requests (origin_api, origin_type, origin_id)` | Solicitudes de un agregado de origen |
| `ix_signature_tokens_request_type` | `signature_tokens (signature_request_id, token_type)` | Anular el token anterior |
| `ix_signature_tokens_expires_at` | `signature_tokens (expires_at)` | Limpieza de tokens vencidos |
| `ix_idempotency_keys_expires_at` | `idempotency_keys (expires_at)` | Limpieza |
| `ix_outbox_events_pending` | `outbox_events (next_attempt_at) WHERE status = 'PENDING'` | Sondeo del relay (ADR-011) |
| `ix_outbox_events_published_at` | `outbox_events (published_at) WHERE status = 'PUBLISHED'` | Limpieza a 7 días (ADR-014) |
| `ix_inbox_events_processed_at` | `inbox_events (processed_at)` | Limpieza a 30 días (ADR-014) |

#### B. Vistas de Lectura

No se requieren.

#### C. Procedimientos Almacenados o Funciones

No se requieren. Sin triggers: la auditoría la arma el backend y la envía a M0 por el outbox (ADR-026).

### 3. Permisos Requeridos

Nombre del rol propuesto: `svc_m11_documents` (el DBA lo ajusta a su convención). Ninguna otra API recibe permisos sobre `ssg_documents`: consultan por el contrato REST de M11.

| Objeto | Permisos |
| :-- | :-- |
| Esquema `ssg_documents` | `USAGE` |
| `document_types`, `documents`, `document_versions`, `signature_requests` | `SELECT`, `INSERT`, `UPDATE` (sin `DELETE`: el borrado es lógico y el plazo de conservación está pendiente) |
| `document_type_access_roles` | `SELECT`, `INSERT`, `DELETE` (se agregan o quitan grupos) |
| `document_links` | `SELECT`, `INSERT`, `DELETE` (quitar un enlace no toca el documento; el enlace no se modifica) |
| `signature_tokens` | `SELECT`, `INSERT`, `UPDATE`, `DELETE` (limpieza de tokens vencidos) |
| `idempotency_keys`, `outbox_events`, `inbox_events` | `SELECT`, `INSERT`, `UPDATE`, `DELETE` (limpieza en lotes, ADR-012 y ADR-014) |

No necesita `shedlock`: sus tareas programadas (expiración de firmas, subidas no confirmadas, limpiezas) son de nivel 1 (ADR-012), con actualización condicional y `SKIP LOCKED`.

### 4. Contrato Esperado por el Mapper MyBatis

- `SELECT` con columnas explícitas y `<resultMap>`; `TEXT[]` y `JSONB` con `TypeHandler`.
- Cambios de estado con `UPDATE … SET status = #{new}, version = version + 1 … WHERE <id> = #{id} AND version = #{expectedVersion}` (`409` si no afecta filas).
- Consumo de tokens de un solo uso: `UPDATE signature_tokens SET consumed_at = now() WHERE token_hash = #{hash} AND token_type = #{type} AND consumed_at IS NULL AND revoked_at IS NULL AND expires_at > now()`, en la misma transacción que el cambio de estado de la solicitud.
- Tareas y relay: `SELECT … FOR UPDATE SKIP LOCKED` con `LIMIT` sobre los índices parciales.
- Idempotencia e inbox: `INSERT … ON CONFLICT DO NOTHING` y lectura del registro existente.
- Enlaces: `INSERT … ON CONFLICT (document_version_id, target_api, target_type, target_id) DO NOTHING` (enlazar dos veces no duplica); lectura de los documentos de un agregado = los propios (`documents` por dueño) más los enlazados (`document_links` por destino), con `UNION ALL`; antes del borrado lógico de una versión, `SELECT EXISTS` en `document_links`.

### 5. Propuesta de Script (referencial, la ejecuta el DBA)

> _Referencial, no ejecutable por el backend. El DBA valida, ajusta a sus estándares (propietarios, ventana de mantenimiento, respaldo) y ejecuta._ PostgreSQL 17. Objetos nuevos, sin datos previos; la carga de los metadatos históricos va por la especificación de migración de M11 (ADR-020).

```sql
BEGIN;

-- 1. Esquema de M11.
CREATE SCHEMA IF NOT EXISTS ssg_documents;
COMMENT ON SCHEMA ssg_documents IS
  'Documentos, versiones y firma digital de SMR (ADR-028, ADR-025, ADR-018). Dueño: M11 document-management.';

-- 2. Tipos de documento.
CREATE TABLE IF NOT EXISTS ssg_documents.document_types (
    document_type_id       UUID          NOT NULL,
    code                   VARCHAR(64)   NOT NULL,
    name                   VARCHAR(200)  NOT NULL,
    max_size_bytes         BIGINT        NOT NULL DEFAULT 31457280,
    allowed_content_types  TEXT[]        NOT NULL DEFAULT '{application/pdf}',
    active                 BOOLEAN       NOT NULL DEFAULT TRUE,
    legacy_id              BIGINT,
    created_at             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_document_types PRIMARY KEY (document_type_id),
    CONSTRAINT uk_document_types_code UNIQUE (code),
    CONSTRAINT uk_document_types_legacy_id UNIQUE (legacy_id),
    CONSTRAINT ck_document_types_max_size CHECK (max_size_bytes > 0 AND max_size_bytes <= 104857600),
    CONSTRAINT ck_document_types_content_types CHECK (cardinality(allowed_content_types) > 0)
);
COMMENT ON TABLE ssg_documents.document_types IS 'Tipos de documento: tamaño máximo y tipos de contenido permitidos.';
COMMENT ON COLUMN ssg_documents.document_types.code IS 'Código estable del tipo.';
COMMENT ON COLUMN ssg_documents.document_types.max_size_bytes IS 'Tamaño máximo en bytes (30 MB por defecto, tope 100 MB).';
COMMENT ON COLUMN ssg_documents.document_types.allowed_content_types IS 'Tipos de contenido permitidos.';
COMMENT ON COLUMN ssg_documents.document_types.legacy_id IS 'Id de file_type en SmartSIG.';

-- 2b. Grupos que ven cada tipo de documento sin API dueña (antes file_type_access_role).
CREATE TABLE IF NOT EXISTS ssg_documents.document_type_access_roles (
    document_type_id  UUID          NOT NULL,
    role_group        VARCHAR(64)   NOT NULL,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_document_type_access_roles PRIMARY KEY (document_type_id, role_group),
    CONSTRAINT fk_document_type_access_roles_type FOREIGN KEY (document_type_id)
        REFERENCES ssg_documents.document_types (document_type_id)
);
COMMENT ON TABLE ssg_documents.document_type_access_roles IS
  'Grupos de Cognito (smr-<role>) que ven los documentos de un tipo cuando no hay API dueña (antes file_type_access_role).';

-- 3. Documentos.
CREATE TABLE IF NOT EXISTS ssg_documents.documents (
    document_id       UUID          NOT NULL,
    document_type_id  UUID          NOT NULL,
    owner_api         VARCHAR(64),
    owner_type        VARCHAR(64),
    owner_id          VARCHAR(64),
    visibility        VARCHAR(10)   NOT NULL DEFAULT 'PRIVATE',
    expires_at        TIMESTAMPTZ,
    legacy_folder_id  BIGINT,
    created_by        VARCHAR(128)  NOT NULL,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version           BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_documents PRIMARY KEY (document_id),
    CONSTRAINT fk_documents_document_type FOREIGN KEY (document_type_id)
        REFERENCES ssg_documents.document_types (document_type_id),
    CONSTRAINT ck_documents_visibility CHECK (visibility IN ('PRIVATE', 'PUBLIC')),
    CONSTRAINT ck_documents_owner CHECK (
        (owner_api IS NULL AND owner_type IS NULL AND owner_id IS NULL)
        OR (owner_api IS NOT NULL AND owner_type IS NOT NULL AND owner_id IS NOT NULL))
);
COMMENT ON TABLE ssg_documents.documents IS 'Documento: un archivo con sus versiones, su dueño y su visibilidad (antes cada file_version; la carpeta file_header la reemplaza el dueño).';
COMMENT ON COLUMN ssg_documents.documents.owner_api IS 'API dueña; decide el acceso (ADR-025 §3.6).';
COMMENT ON COLUMN ssg_documents.documents.owner_type IS 'Agregado dueño.';
COMMENT ON COLUMN ssg_documents.documents.owner_id IS 'Id del agregado dueño.';
COMMENT ON COLUMN ssg_documents.documents.visibility IS 'PRIVATE o PUBLIC (solo PUBLIC se abre sin sesión).';
COMMENT ON COLUMN ssg_documents.documents.expires_at IS 'Vencimiento de documentos temporales (ZIP).';
COMMENT ON COLUMN ssg_documents.documents.legacy_folder_id IS 'id_fileheader de SmartSIG: carpeta de origen (varios documentos por carpeta).';
COMMENT ON COLUMN ssg_documents.documents.created_by IS 'Id opaco de quien lo creó.';

-- 4. Versiones (inmutables salvo estado y resultado de la validación).
CREATE TABLE IF NOT EXISTS ssg_documents.document_versions (
    document_version_id    UUID           NOT NULL,
    document_id            UUID           NOT NULL,
    version_number         INTEGER        NOT NULL,
    status                 VARCHAR(20)    NOT NULL,
    original_file_name     VARCHAR(255)   NOT NULL,
    declared_content_type  VARCHAR(127)   NOT NULL,
    detected_content_type  VARCHAR(127),
    declared_size_bytes    BIGINT         NOT NULL,
    size_bytes             BIGINT,
    sha256                 CHAR(64),
    object_key             VARCHAR(1024)  NOT NULL,
    source_version_id      UUID,
    rejection_reason       VARCHAR(64),
    legacy_id              BIGINT,
    legacy_signed          BOOLEAN        NOT NULL DEFAULT FALSE,
    uploaded_by            VARCHAR(128)   NOT NULL,
    created_at             TIMESTAMPTZ    NOT NULL DEFAULT now(),
    status_changed_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    version                BIGINT         NOT NULL DEFAULT 1,
    CONSTRAINT pk_document_versions PRIMARY KEY (document_version_id),
    CONSTRAINT fk_document_versions_document FOREIGN KEY (document_id)
        REFERENCES ssg_documents.documents (document_id),
    CONSTRAINT fk_document_versions_source FOREIGN KEY (source_version_id)
        REFERENCES ssg_documents.document_versions (document_version_id),
    CONSTRAINT uk_document_versions_number UNIQUE (document_id, version_number),
    CONSTRAINT uk_document_versions_object_key UNIQUE (object_key),
    CONSTRAINT uk_document_versions_legacy_id UNIQUE (legacy_id),
    CONSTRAINT ck_document_versions_status CHECK (
        status IN ('PENDING_UPLOAD', 'SCANNING', 'AVAILABLE', 'REJECTED', 'DELETED')),
    CONSTRAINT ck_document_versions_number CHECK (version_number > 0),
    CONSTRAINT ck_document_versions_declared_size CHECK (declared_size_bytes > 0),
    CONSTRAINT ck_document_versions_size CHECK (size_bytes IS NULL OR size_bytes > 0),
    CONSTRAINT ck_document_versions_rejection CHECK (status <> 'REJECTED' OR rejection_reason IS NOT NULL)
);
COMMENT ON TABLE ssg_documents.document_versions IS 'Versión inmutable de un documento; el binario está en S3 (antes file_version).';
COMMENT ON COLUMN ssg_documents.document_versions.status IS 'PENDING_UPLOAD, SCANNING, AVAILABLE, REJECTED o DELETED.';
COMMENT ON COLUMN ssg_documents.document_versions.original_file_name IS 'Nombre original; solo para la descarga.';
COMMENT ON COLUMN ssg_documents.document_versions.declared_content_type IS 'Tipo declarado y firmado en la URL de subida.';
COMMENT ON COLUMN ssg_documents.document_versions.detected_content_type IS 'Tipo detectado por el contenido al validar.';
COMMENT ON COLUMN ssg_documents.document_versions.declared_size_bytes IS 'Tamaño declarado y firmado en la URL de subida.';
COMMENT ON COLUMN ssg_documents.document_versions.size_bytes IS 'Tamaño real tras validar.';
COMMENT ON COLUMN ssg_documents.document_versions.sha256 IS 'SHA-256 en hexadecimal.';
COMMENT ON COLUMN ssg_documents.document_versions.object_key IS 'Clave opaca del objeto en S3.';
COMMENT ON COLUMN ssg_documents.document_versions.source_version_id IS 'Versión de origen de una versión firmada.';
COMMENT ON COLUMN ssg_documents.document_versions.rejection_reason IS 'Motivo tipado del rechazo.';
COMMENT ON COLUMN ssg_documents.document_versions.legacy_id IS 'id_file de SmartSIG.';
COMMENT ON COLUMN ssg_documents.document_versions.legacy_signed IS 'Versión firmada en SmartSIG (título [F]), sin SignatureRequest.';
COMMENT ON COLUMN ssg_documents.document_versions.uploaded_by IS 'Id opaco de quien subió la versión.';

-- 4b. Enlaces de una versión a otro agregado, sin copiar el binario (antes file_link).
CREATE TABLE IF NOT EXISTS ssg_documents.document_links (
    document_link_id          UUID          NOT NULL,
    document_version_id       UUID          NOT NULL,
    target_api                VARCHAR(64)   NOT NULL,
    target_type               VARCHAR(64)   NOT NULL,
    target_id                 VARCHAR(64)   NOT NULL,
    display_document_type_id  UUID,
    legacy_folder_id          BIGINT,
    created_by                VARCHAR(128)  NOT NULL,
    created_at                TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_document_links PRIMARY KEY (document_link_id),
    CONSTRAINT fk_document_links_version FOREIGN KEY (document_version_id)
        REFERENCES ssg_documents.document_versions (document_version_id),
    CONSTRAINT fk_document_links_display_type FOREIGN KEY (display_document_type_id)
        REFERENCES ssg_documents.document_types (document_type_id),
    CONSTRAINT uk_document_links_version_target UNIQUE (document_version_id, target_api, target_type, target_id)
);
COMMENT ON TABLE ssg_documents.document_links IS
  'Versión de un documento mostrada en otro agregado sin copiarla ni cambiar su dueño (antes file_link; ADR-028 §3.5).';
COMMENT ON COLUMN ssg_documents.document_links.document_version_id IS 'Versión enlazada (foto: no sigue a las versiones nuevas).';
COMMENT ON COLUMN ssg_documents.document_links.target_api IS 'API destino; decide el acceso por este enlace.';
COMMENT ON COLUMN ssg_documents.document_links.target_type IS 'Agregado destino.';
COMMENT ON COLUMN ssg_documents.document_links.target_id IS 'Id del agregado destino.';
COMMENT ON COLUMN ssg_documents.document_links.display_document_type_id IS 'Tipo con que se muestra en el destino (antes file_link.id_filetype).';
COMMENT ON COLUMN ssg_documents.document_links.legacy_folder_id IS 'id_fileheader de la carpeta destino en SmartSIG.';

-- 5. Solicitudes de firma.
CREATE TABLE IF NOT EXISTS ssg_documents.signature_requests (
    signature_request_id     UUID          NOT NULL,
    document_id              UUID          NOT NULL,
    document_version_id      UUID          NOT NULL,
    document_sha256          CHAR(64)      NOT NULL,
    signer_person_id         UUID          NOT NULL,
    signature_format         VARCHAR(10)   NOT NULL DEFAULT 'PADES',
    signature_level          CHAR(1)       NOT NULL DEFAULT 'B',
    signature_reason         VARCHAR(255),
    signer_role              VARCHAR(100),
    visible_signature        BOOLEAN       NOT NULL DEFAULT TRUE,
    stamp_page               INTEGER,
    stamp_position_x         INTEGER,
    stamp_position_y         INTEGER,
    certification_signature  BOOLEAN       NOT NULL DEFAULT FALSE,
    origin_api               VARCHAR(64)   NOT NULL,
    origin_type              VARCHAR(64)   NOT NULL,
    origin_id                VARCHAR(64)   NOT NULL,
    status                   VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
    failure_reason           VARCHAR(64),
    signed_version_id        UUID,
    requested_by             VARCHAR(128)  NOT NULL,
    created_at               TIMESTAMPTZ   NOT NULL DEFAULT now(),
    expires_at               TIMESTAMPTZ   NOT NULL,
    signed_at                TIMESTAMPTZ,
    status_changed_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                  BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_signature_requests PRIMARY KEY (signature_request_id),
    CONSTRAINT fk_signature_requests_document FOREIGN KEY (document_id)
        REFERENCES ssg_documents.documents (document_id),
    CONSTRAINT fk_signature_requests_version FOREIGN KEY (document_version_id)
        REFERENCES ssg_documents.document_versions (document_version_id),
    CONSTRAINT fk_signature_requests_signed_version FOREIGN KEY (signed_version_id)
        REFERENCES ssg_documents.document_versions (document_version_id),
    CONSTRAINT ck_signature_requests_format CHECK (signature_format IN ('PADES')),
    CONSTRAINT ck_signature_requests_level CHECK (signature_level IN ('B', 'T')),
    CONSTRAINT ck_signature_requests_status CHECK (
        status IN ('PENDING', 'IN_PROGRESS', 'SIGNED', 'REJECTED', 'CANCELLED', 'EXPIRED')),
    CONSTRAINT ck_signature_requests_signed CHECK (
        status <> 'SIGNED' OR (signed_version_id IS NOT NULL AND signed_at IS NOT NULL)),
    CONSTRAINT ck_signature_requests_expires CHECK (expires_at > created_at),
    CONSTRAINT ck_signature_requests_stamp CHECK (
        (stamp_page IS NULL OR stamp_page > 0)
        AND (stamp_position_x IS NULL OR stamp_position_x >= 0)
        AND (stamp_position_y IS NULL OR stamp_position_y >= 0))
);
COMMENT ON TABLE ssg_documents.signature_requests IS 'Solicitud de firma digital con FIRMA PERÚ de una versión cerrada (ADR-018). No guarda el DNI.';
COMMENT ON COLUMN ssg_documents.signature_requests.document_sha256 IS 'Hash de la versión al crear la solicitud.';
COMMENT ON COLUMN ssg_documents.signature_requests.signer_person_id IS 'PersonId del firmante esperado (M01).';
COMMENT ON COLUMN ssg_documents.signature_requests.signature_level IS 'Nivel PAdES: B, o T con sello de tiempo.';
COMMENT ON COLUMN ssg_documents.signature_requests.certification_signature IS 'Firma de certificación (solo la última de una secuencia).';
COMMENT ON COLUMN ssg_documents.signature_requests.origin_api IS 'API que pidió la firma.';
COMMENT ON COLUMN ssg_documents.signature_requests.origin_type IS 'Agregado que pidió la firma.';
COMMENT ON COLUMN ssg_documents.signature_requests.origin_id IS 'Id del agregado que pidió la firma.';
COMMENT ON COLUMN ssg_documents.signature_requests.status IS 'PENDING, IN_PROGRESS, SIGNED, REJECTED, CANCELLED o EXPIRED.';
COMMENT ON COLUMN ssg_documents.signature_requests.failure_reason IS 'Código del motivo de rechazo, cancelación o vencimiento.';
COMMENT ON COLUMN ssg_documents.signature_requests.signed_version_id IS 'Versión firmada resultante.';
COMMENT ON COLUMN ssg_documents.signature_requests.requested_by IS 'Id opaco de quien pidió la firma.';

-- 6. Tokens de la sesión de firma (solo el hash).
CREATE TABLE IF NOT EXISTS ssg_documents.signature_tokens (
    token_hash            CHAR(64)      NOT NULL,
    signature_request_id  UUID          NOT NULL,
    token_type            VARCHAR(10)   NOT NULL,
    expires_at            TIMESTAMPTZ   NOT NULL,
    consumed_at           TIMESTAMPTZ,
    revoked_at            TIMESTAMPTZ,
    created_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_signature_tokens PRIMARY KEY (token_hash),
    CONSTRAINT fk_signature_tokens_request FOREIGN KEY (signature_request_id)
        REFERENCES ssg_documents.signature_requests (signature_request_id),
    CONSTRAINT ck_signature_tokens_type CHECK (token_type IN ('PARAM', 'DOWNLOAD', 'UPLOAD'))
);
COMMENT ON TABLE ssg_documents.signature_tokens IS 'Hash SHA-256 de los tokens de la sesión de firma; el token nunca se guarda.';
COMMENT ON COLUMN ssg_documents.signature_tokens.token_type IS 'PARAM, DOWNLOAD o UPLOAD.';
COMMENT ON COLUMN ssg_documents.signature_tokens.consumed_at IS 'Uso único de PARAM y UPLOAD.';
COMMENT ON COLUMN ssg_documents.signature_tokens.revoked_at IS 'Anulado al emitir uno nuevo.';

-- 7. Claves de idempotencia (ADR-009).
CREATE TABLE IF NOT EXISTS ssg_documents.idempotency_keys (
    requester_id          VARCHAR(128)  NOT NULL,
    operation             VARCHAR(128)  NOT NULL,
    idempotency_key       VARCHAR(255)  NOT NULL,
    request_hash          CHAR(64)      NOT NULL,
    status                VARCHAR(12)   NOT NULL,
    response_status       SMALLINT,
    response_resource_id  VARCHAR(64),
    created_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    expires_at            TIMESTAMPTZ   NOT NULL,
    CONSTRAINT pk_idempotency_keys PRIMARY KEY (requester_id, operation, idempotency_key),
    CONSTRAINT ck_idempotency_keys_status CHECK (status IN ('IN_PROGRESS', 'COMPLETED'))
);
COMMENT ON TABLE ssg_documents.idempotency_keys IS 'Claves Idempotency-Key de los POST críticos (ADR-009).';

-- 8. Outbox (ADR-011): eventos, tareas y auditoría hacia M0.
CREATE TABLE IF NOT EXISTS ssg_documents.outbox_events (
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
COMMENT ON TABLE ssg_documents.outbox_events IS 'Mensajes a publicar en RabbitMQ, escritos en la transacción del cambio (ADR-011).';

-- 9. Inbox (ADR-010, ADR-014).
CREATE TABLE IF NOT EXISTS ssg_documents.inbox_events (
    consumer      VARCHAR(128)  NOT NULL,
    event_id      UUID          NOT NULL,
    event_type    VARCHAR(128)  NOT NULL,
    processed_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_inbox_events PRIMARY KEY (consumer, event_id)
);
COMMENT ON TABLE ssg_documents.inbox_events IS 'Mensajes ya procesados por consumidor; sin cuerpo (ADR-014).';

-- 10. Índices.
CREATE INDEX IF NOT EXISTS ix_documents_owner ON ssg_documents.documents (owner_api, owner_type, owner_id);
CREATE INDEX IF NOT EXISTS ix_documents_expires_at ON ssg_documents.documents (expires_at) WHERE expires_at IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_documents_document_type_id ON ssg_documents.documents (document_type_id);
CREATE INDEX IF NOT EXISTS ix_documents_legacy_folder_id
    ON ssg_documents.documents (legacy_folder_id) WHERE legacy_folder_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_document_links_target
    ON ssg_documents.document_links (target_api, target_type, target_id);
CREATE INDEX IF NOT EXISTS ix_document_versions_document_status
    ON ssg_documents.document_versions (document_id, status, version_number DESC);
CREATE INDEX IF NOT EXISTS ix_document_versions_pending_upload
    ON ssg_documents.document_versions (created_at) WHERE status = 'PENDING_UPLOAD';
CREATE INDEX IF NOT EXISTS ix_document_versions_source_version_id
    ON ssg_documents.document_versions (source_version_id) WHERE source_version_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_signature_requests_open_expires_at
    ON ssg_documents.signature_requests (expires_at) WHERE status IN ('PENDING', 'IN_PROGRESS');
CREATE INDEX IF NOT EXISTS ix_signature_requests_version_signer
    ON ssg_documents.signature_requests (document_version_id, signer_person_id);
CREATE INDEX IF NOT EXISTS ix_signature_requests_signer
    ON ssg_documents.signature_requests (signer_person_id, status);
CREATE INDEX IF NOT EXISTS ix_signature_requests_origin
    ON ssg_documents.signature_requests (origin_api, origin_type, origin_id);
CREATE INDEX IF NOT EXISTS ix_signature_tokens_request_type
    ON ssg_documents.signature_tokens (signature_request_id, token_type);
CREATE INDEX IF NOT EXISTS ix_signature_tokens_expires_at ON ssg_documents.signature_tokens (expires_at);
CREATE INDEX IF NOT EXISTS ix_idempotency_keys_expires_at ON ssg_documents.idempotency_keys (expires_at);
CREATE INDEX IF NOT EXISTS ix_outbox_events_pending
    ON ssg_documents.outbox_events (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS ix_outbox_events_published_at
    ON ssg_documents.outbox_events (published_at) WHERE status = 'PUBLISHED';
CREATE INDEX IF NOT EXISTS ix_inbox_events_processed_at ON ssg_documents.inbox_events (processed_at);

-- 11. Permisos mínimos del rol de aplicación de M11 (crear el rol si no existe, con la convención del DBA).
REVOKE ALL ON SCHEMA ssg_documents FROM PUBLIC;
GRANT USAGE ON SCHEMA ssg_documents TO svc_m11_documents;
GRANT SELECT, INSERT, UPDATE ON
    ssg_documents.document_types,
    ssg_documents.documents,
    ssg_documents.document_versions,
    ssg_documents.signature_requests
    TO svc_m11_documents;
GRANT SELECT, INSERT, DELETE ON
    ssg_documents.document_type_access_roles,
    ssg_documents.document_links
    TO svc_m11_documents;
GRANT SELECT, INSERT, UPDATE, DELETE ON
    ssg_documents.signature_tokens,
    ssg_documents.idempotency_keys,
    ssg_documents.outbox_events,
    ssg_documents.inbox_events
    TO svc_m11_documents;

COMMIT;
```

**Verificación posterior (solo lectura):**

```sql
-- Tablas creadas (deben ser 10).
SELECT table_name FROM information_schema.tables
WHERE table_schema = 'ssg_documents' ORDER BY table_name;

-- Restricciones por tabla.
SELECT conrelid::regclass AS table_name, conname, contype
FROM pg_constraint
WHERE connamespace = 'ssg_documents'::regnamespace
ORDER BY 1, 2;

-- Índices.
SELECT tablename, indexname FROM pg_indexes
WHERE schemaname = 'ssg_documents' ORDER BY tablename, indexname;

-- Permisos: solo el rol de M11.
SELECT grantee, table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'ssg_documents'
ORDER BY grantee, table_name, privilege_type;
```

**Reversión** (solo antes de cargar datos; después se corrige con un cambio nuevo):

```sql
BEGIN;
DROP TABLE IF EXISTS ssg_documents.inbox_events;
DROP TABLE IF EXISTS ssg_documents.outbox_events;
DROP TABLE IF EXISTS ssg_documents.idempotency_keys;
DROP TABLE IF EXISTS ssg_documents.signature_tokens;
DROP TABLE IF EXISTS ssg_documents.signature_requests;
DROP TABLE IF EXISTS ssg_documents.document_links;
DROP TABLE IF EXISTS ssg_documents.document_versions;
DROP TABLE IF EXISTS ssg_documents.documents;
DROP TABLE IF EXISTS ssg_documents.document_type_access_roles;
DROP TABLE IF EXISTS ssg_documents.document_types;
DROP SCHEMA IF EXISTS ssg_documents;
COMMIT;
```

**Consideraciones:**

- **Permisos:** ningún `GRANT` a los roles de las demás APIs; M01 deja de tener documentos en `ssg_security` (ADR-028).
- **Migración:** los metadatos de `file_type`, `file_type_access_role`, `file_version` y `file_link` de SmartSIG se cargan aquí según [`docs/migracion/m11-document-management.md`](../../../docs/migracion/m11-document-management.md); los scripts los escribe y ejecuta el DBA (ADR-020). Volumen aproximado: 1,65 millones de documentos y de versiones (cada `file_version` es un archivo; solo 16 son versiones de otro) y unos 71 500 enlaces. Las carpetas (`file_header`) no son una tabla en SMR: su id queda en `legacy_folder_id`. Para esa carga conviene crear los índices después de insertar.
- **Auditoría:** sin triggers. Los cambios de los agregados auditados de M11 viajan cifrados por `outbox_events` a M0 (ADR-026); por eso esta API tiene outbox aunque algunos de sus mensajes no sean eventos.
- **Sin borrado físico:** documentos, versiones y solicitudes no se borran hasta que PROCIENCIA defina el plazo de conservación por tipo (ADR-025 §3.9). Los enlaces sí se borran (quitar un enlace no toca el documento), y la API rechaza el borrado lógico de una versión mientras esté enlazada en otro agregado.
- **Bloqueos:** objetos nuevos, sin consumidores; no hay tiempo de bloqueo relevante.
