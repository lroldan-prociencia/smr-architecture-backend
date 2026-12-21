---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: por definir
documentedCommit: sin-commits
updated: 2026-12-17
status: vigente
---

# Solicitudes al DBA — M01 `platform-security`

Registro de especificaciones generadas con `/solicitud-dba`. El backend no ejecuta DDL (ADR-003): el DBA valida, ajusta y ejecuta. Diseño de origen: [ADR-017](../../../docs/adr/ADR-017-m01-platform-security.md) (una API con módulos internos `access`, `person`, `catalog` y `notification`; `document` salió a M11 por [ADR-028](../../../docs/adr/ADR-028-documentos-api-propia.md)) y [ADR-029](../../../docs/adr/ADR-029-identidad-usuarios-m01.md) (usuarios, credenciales, segundo factor, sesiones, roles y menús en M01; **Propuesto**). Datos de origen: [especificación de migración de M01](../../../docs/migracion/m01-platform-security.md).

| Fecha | Objetos solicitados | Caso de uso | Estado |
| :-- | :-- | :-- | :-- |
| 2026-12-17 | Esquema `ssg_security`. **Script 1:** `persons`, `person_contacts`, `person_identity_documents`, `institutions`, `bank_account_details`, `catalog_types`, `catalog_items`, `message_templates`, `notifications`, `organizational_units`; tablas técnicas `idempotency_keys` (ADR-009), `outbox_events` (ADR-011) e `inbox_events` (ADR-010, ADR-014); índices y rol de aplicación de M01. **Script 2 (condicionado a ADR-029):** `users`, `roles`, `user_roles`, `menu_items`, `role_menu_items`, `user_sessions`, `session_refresh_tokens`, `trusted_devices`, `login_challenges`, `password_reset_tokens`. | Maestro de personas e instituciones con sus datos bancarios (único escritor, ADR-017); catálogos comunes; plantillas y avisos; unidades orgánicas; inicio de sesión con contraseña y código por correo, sesiones con renovación rotativa, equipos confiables, roles y menús por rol (ADR-029); publicación de eventos y auditoría por outbox (ADR-011, ADR-026) | `Solicitada` |

## Especificación — solicitud 2026-12-17

> **Nombres en inglés:** en SMR todos los objetos de base de datos (esquemas, tablas, columnas, índices, restricciones) van en inglés `snake_case` (ADR-006), aunque el lineamiento general del DBA pida nombres en español.

### 1. Resumen de la Solicitud

- **Microservicio / Contexto:** M01 `platform-security` (ADR-017), esquema `ssg_security`.
- **Objetivo funcional:**
  - `person`: guardar a las personas naturales y jurídicas, sus contactos, sus otros documentos de identidad y sus cuentas bancarias. M01 es el **único escritor** de estos datos; las demás APIs los piden por su contrato o por eventos. Reemplaza `persona`, `persona_contacto`, `persona_otro_docu` y `persona_cta_bco` de SmartSIG.
  - `catalog`: catálogos comunes (tipo de documento, sexo, país, ubigeo, idioma, unidad de medida, áreas OCDE, bancos). Reemplaza `lista`, `ubigeo`, `paises_registro`, `idioma` y `unidad_medida`.
  - `notification`: plantillas de mensajes y avisos a los usuarios. Reemplaza `message_template` y los avisos en pantalla.
  - `access`: unidades orgánicas (antes `area`) y, en el script 2, usuarios con contraseña Argon2, segundo factor por correo, equipos confiables, sesiones con token de renovación rotativo, roles y menús por rol (ADR-029). Reemplaza `user_auth`, `user_sesion`, `user_dispositivo_seguro`, `role`, `user_role`, `menu` y `menu_role`, **sin migrar** roles, menús, sesiones ni equipos confiables.
- **Tipo de requerimiento:** creación de esquema, tablas, índices y permisos.
- **Por qué hay dos scripts:** ADR-029 está **Propuesto**: infraestructura aún debe confirmar que M01 emite el token del usuario. El script 1 no depende de esa decisión y puede ejecutarse ya; el script 2 (tablas de usuarios y sesiones) se ejecuta cuando ADR-029 se acepte. Si cambia algo, se revisa esta solicitud antes de ejecutarlo.

### 2. Especificación de Objetos Requeridos

Ids nuevos en `UUID` generados por la aplicación (UUID v7). Los estados van como `VARCHAR` con `CHECK` sobre los valores del `enum` del dominio. Todos los agregados llevan `version` para bloqueo optimista (ADR-008). Los ids de SmartSIG se guardan en `legacy_id` para que las demás APIs traduzcan sus referencias en la migración (ADR-020).

**Referencias entre módulos internos:** `person`, `catalog`, `notification` y `access` no comparten tablas (ADR-017 §3.3). Por eso un valor de catálogo se guarda como su código (`*_code`), **sin llave foránea** a `catalog_items`: el módulo lo valida por el caso de uso de `catalog`. Solo hay llave foránea dentro de un mismo módulo, y de `users` a `persons` (el usuario es siempre una persona).

#### A. Tablas (`snake_case`)

##### Módulo `person`

**`persons`** — persona natural (`Person`; SmartSIG: `persona` con `tipo_per = 'N'`). Datos personales: solo los escribe M01.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `person_id` | `UUID` | `NOT NULL` | PK | Id de la persona (el `PersonId` que guardan las demás APIs) |
| `document_type_code` | `VARCHAR(32)` | `NOT NULL` | UK parcial con `document_number` entre activas | Tipo de documento de identidad (catálogo) |
| `document_number` | `VARCHAR(20)` | `NOT NULL` | ídem | Número de documento, normalizado sin espacios |
| `paternal_surname` | `VARCHAR(100)` | `NULL` | — | Apellido paterno |
| `maternal_surname` | `VARCHAR(100)` | `NULL` | — | Apellido materno |
| `given_names` | `VARCHAR(150)` | `NOT NULL` | — | Nombres |
| `sex_code` | `VARCHAR(32)` | `NULL` | — | Sexo (catálogo) |
| `birth_date` | `DATE` | `NULL` | — | Fecha de nacimiento |
| `birth_country_code` | `VARCHAR(32)` | `NULL` | — | País de nacimiento (catálogo) |
| `birth_ubigeo_code` | `VARCHAR(32)` | `NULL` | — | Ubigeo de nacimiento (catálogo) |
| `address` | `VARCHAR(500)` | `NULL` | — | Dirección |
| `address_ubigeo_code` | `VARCHAR(32)` | `NULL` | — | Ubigeo de la dirección (catálogo) |
| `domiciled` | `BOOLEAN` | `NULL` | — | Domiciliado en el Perú |
| `foreign_national` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | — | Extranjero (SmartSIG: `is_extranjero`) |
| `tax_id` | `VARCHAR(11)` | `NULL` | — | RUC propio, si tiene |
| `dina_researcher_id` | `VARCHAR(32)` | `NULL` | — | Id de investigador en DINA |
| `orcid` | `VARCHAR(19)` | `NULL` | — | ORCID (`0000-0000-0000-0000`) |
| `scopus_author_id` | `VARCHAR(32)` | `NULL` | — | Id de autor en Scopus |
| `renacyt_qualified` | `BOOLEAN` | `NULL` | — | Calificado en RENACYT |
| `renacyt_checked_at` | `TIMESTAMPTZ` | `NULL` | — | Última consulta a RENACYT |
| `status` | `VARCHAR(10)` | `NOT NULL DEFAULT 'ACTIVE'` | CHECK `IN ('ACTIVE','INACTIVE')` | Estado |
| `legacy_id` | `BIGINT` | `NULL` | UK | `id_persona` de SmartSIG |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas de registro y cambio |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`person_contacts`** — correos y teléfonos de una persona (SmartSIG: `persona_contacto`).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `person_contact_id` | `UUID` | `NOT NULL` | PK | Id del contacto |
| `person_id` | `UUID` | `NOT NULL` | FK → `persons` | Persona |
| `contact_type` | `VARCHAR(10)` | `NOT NULL` | CHECK `IN ('EMAIL','PHONE','MOBILE')` | Tipo de contacto |
| `contact_value` | `VARCHAR(254)` | `NOT NULL` | — | Correo o número |
| `is_primary` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | UK parcial: uno principal por persona y tipo | Contacto principal de su tipo |
| `legacy_id` | `BIGINT` | `NULL` | — | Id de `persona_contacto` |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |

**`person_identity_documents`** — otros documentos de identidad de una persona (SmartSIG: `persona_otro_docu`).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `person_identity_document_id` | `UUID` | `NOT NULL` | PK | Id |
| `person_id` | `UUID` | `NOT NULL` | FK → `persons`; UK con tipo y número | Persona |
| `document_type_code` | `VARCHAR(32)` | `NOT NULL` | UK | Tipo (catálogo) |
| `document_number` | `VARCHAR(20)` | `NOT NULL` | UK | Número normalizado |
| `legacy_id` | `BIGINT` | `NULL` | — | Id de `persona_otro_docu` |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Registro |

**`institutions`** — persona jurídica (`Institution`; SmartSIG: `persona` con `tipo_per = 'J'`).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `institution_id` | `UUID` | `NOT NULL` | PK | Id de la institución |
| `legal_name` | `VARCHAR(500)` | `NOT NULL` | — | Razón social |
| `acronym` | `VARCHAR(50)` | `NULL` | — | Sigla |
| `tax_id` | `VARCHAR(20)` | `NULL` | — (índice, sin UK: el legado tiene repetidos) | RUC o identificador tributario extranjero |
| `institution_type_code` | `VARCHAR(32)` | `NULL` | — | Tipo de entidad (catálogo `TIPO_ENTIDAD`) |
| `country_code` | `VARCHAR(32)` | `NULL` | — | País (catálogo) |
| `ubigeo_code` | `VARCHAR(32)` | `NULL` | — | Ubigeo (catálogo) |
| `status` | `VARCHAR(10)` | `NOT NULL DEFAULT 'ACTIVE'` | CHECK `IN ('ACTIVE','INACTIVE')` | Estado |
| `legacy_id` | `BIGINT` | `NULL` | UK | `id_persona` de SmartSIG |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`bank_account_details`** — cuentas bancarias de una persona o institución (`BankAccountDetails`; SmartSIG: `persona_cta_bco`). Varias por titular, cada una con su estado y moneda. La API devuelve el número enmascarado salvo con permiso de pagos.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `bank_account_details_id` | `UUID` | `NOT NULL` | PK | Id de la cuenta |
| `holder_person_id` | `UUID` | `NULL` | FK → `persons`; CHECK exactamente un titular | Titular persona |
| `holder_institution_id` | `UUID` | `NULL` | FK → `institutions`; ídem | Titular institución |
| `bank_code` | `VARCHAR(32)` | `NOT NULL` | — | Banco (catálogo) |
| `country_code` | `VARCHAR(32)` | `NULL` | — | País del banco (catálogo) |
| `bank_city`, `bank_location` | `VARCHAR(100)` | `NULL` | — | Ciudad y plaza del banco |
| `bank_address` | `VARCHAR(300)` | `NULL` | — | Dirección del banco |
| `branch_number` | `VARCHAR(20)` | `NULL` | — | Número de sucursal |
| `currency_code` | `CHAR(3)` | `NOT NULL` | — | Moneda ISO 4217 |
| `account_number` | `VARCHAR(34)` | `NULL` | CHECK al menos uno de número, CCI o IBAN | Número de cuenta normalizado |
| `interbank_code` | `VARCHAR(20)` | `NULL` | ídem | CCI |
| `iban` | `VARCHAR(34)` | `NULL` | ídem | IBAN |
| `swift_code` | `VARCHAR(11)` | `NULL` | — | SWIFT/BIC |
| `aba_routing_number` | `VARCHAR(9)` | `NULL` | — | ABA |
| `bsb_code` | `VARCHAR(6)` | `NULL` | — | BSB |
| `clabe` | `VARCHAR(18)` | `NULL` | — | CLABE |
| `cbu` | `VARCHAR(22)` | `NULL` | — | CBU |
| `transit_number` | `VARCHAR(9)` | `NULL` | — | Número de tránsito |
| `intermediary_bank_code` | `VARCHAR(32)` | `NULL` | — | Banco intermediario (catálogo) |
| `intermediary_bank_city` | `VARCHAR(100)` | `NULL` | — | Ciudad del banco intermediario |
| `intermediary_bank_address` | `VARCHAR(300)` | `NULL` | — | Dirección del banco intermediario |
| `intermediary_aba` | `VARCHAR(9)` | `NULL` | — | ABA del banco intermediario |
| `intermediary_swift` | `VARCHAR(11)` | `NULL` | — | SWIFT del banco intermediario |
| `intermediary_beneficiary_swift` | `VARCHAR(11)` | `NULL` | — | SWIFT de la cuenta acreditada en el intermediario |
| `status` | `VARCHAR(10)` | `NOT NULL DEFAULT 'ACTIVE'` | CHECK `IN ('ACTIVE','INACTIVE')` | Estado |
| `legacy_person_id`, `legacy_sequence` | `BIGINT`, `INTEGER` | `NULL` | UK los dos | `id_persona` e `id_corr` de SmartSIG |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

##### Módulo `catalog`

**`catalog_types`** — tipo de catálogo (`CatalogType`; SmartSIG: `lista.entidad`, más ubigeo, países, idiomas y unidades de medida).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `catalog_type_id` | `UUID` | `NOT NULL` | PK | Id |
| `code` | `VARCHAR(64)` | `NOT NULL` | UK | Código estable (ej. `DOCUMENT_TYPE`, `COUNTRY`, `UBIGEO`) |
| `name` | `VARCHAR(200)` | `NOT NULL` | — | Nombre en español |
| `hierarchical` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | — | Si sus ítems tienen padre (ubigeo, áreas OCDE) |
| `active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | — | Vigente |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`catalog_items`** — ítem de catálogo (`CatalogItem`; SmartSIG: `lista` y tablas de catálogo).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `catalog_item_id` | `UUID` | `NOT NULL` | PK | Id |
| `catalog_type_id` | `UUID` | `NOT NULL` | FK → `catalog_types`; UK con `code` | Tipo |
| `code` | `VARCHAR(32)` | `NOT NULL` | UK | Código que guardan los demás módulos (`*_code`) |
| `name` | `VARCHAR(500)` | `NOT NULL` | — | Nombre en español |
| `name_en` | `VARCHAR(500)` | `NULL` | — | Nombre en inglés |
| `external_code` | `VARCHAR(32)` | `NULL` | — | Código oficial externo (ISO de país, INEI del ubigeo) |
| `parent_catalog_item_id` | `UUID` | `NULL` | FK → `catalog_items` | Ítem padre (jerárquicos) |
| `sort_order` | `INTEGER` | `NOT NULL DEFAULT 0` | — | Orden de presentación |
| `attributes` | `JSONB` | `NULL` | — | Datos propios del tipo (ej. año del ubigeo); sin datos personales |
| `active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | — | Vigente |
| `legacy_id` | `VARCHAR(64)` | `NULL` | — | Id o código de origen en SmartSIG |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

##### Módulo `notification`

**`message_templates`** — plantilla de mensaje (`MessageTemplate`; SmartSIG: `message_template`).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `message_template_id` | `UUID` | `NOT NULL` | PK | Id |
| `code` | `VARCHAR(64)` | `NOT NULL` | UK | Código estable (ej. `LOGIN_CODE`, `EVALUATOR_INVITATION`) |
| `name` | `VARCHAR(200)` | `NOT NULL` | — | Nombre |
| `channel` | `VARCHAR(10)` | `NOT NULL` | CHECK `IN ('EMAIL','IN_APP')` | Canal |
| `subject` | `VARCHAR(500)` | `NULL` | — | Asunto (correo) o título (aviso) |
| `body` | `TEXT` | `NOT NULL` | — | Cuerpo con marcadores de parámetros |
| `body_format` | `VARCHAR(10)` | `NOT NULL DEFAULT 'HTML'` | CHECK `IN ('HTML','TEXT')` | Formato del cuerpo |
| `active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | — | Vigente |
| `legacy_id` | `BIGINT` | `NULL` | UK | Id de `message_template` |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`notifications`** — aviso en pantalla para un usuario (`Notification`, canal `IN_APP`). Los correos no se guardan aquí: salen por la cola de `notification` y su resultado va al log (ADR-017 §3.3). **El código del segundo factor nunca se guarda en esta tabla** (ADR-029 §3.5).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `notification_id` | `UUID` | `NOT NULL` | PK | Id |
| `recipient_person_id` | `UUID` | `NOT NULL` | — (id de `person`, sin FK entre módulos) | Persona destinataria |
| `message_template_id` | `UUID` | `NULL` | FK → `message_templates` | Plantilla usada |
| `title` | `VARCHAR(500)` | `NOT NULL` | — | Título ya armado |
| `body` | `TEXT` | `NOT NULL` | — | Texto ya armado, sin datos sensibles |
| `link` | `VARCHAR(1000)` | `NULL` | — | Ruta del frontend a la que lleva |
| `read_at` | `TIMESTAMPTZ` | `NULL` | — | Cuándo lo leyó |
| `expires_at` | `TIMESTAMPTZ` | `NULL` | — | Hasta cuándo se muestra |
| `source_event_id` | `UUID` | `NULL` | UK con `recipient_person_id` | Evento que lo originó (no duplica avisos) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Registro |

##### Módulo `access` (script 1)

**`organizational_units`** — unidad orgánica de PROCIENCIA (`OrganizationalUnit`; SmartSIG: `area`).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `organizational_unit_id` | `UUID` | `NOT NULL` | PK | Id |
| `parent_organizational_unit_id` | `UUID` | `NULL` | FK → `organizational_units` | Unidad superior |
| `code` | `VARCHAR(32)` | `NULL` | UK | Sigla o código |
| `name` | `VARCHAR(300)` | `NOT NULL` | — | Nombre |
| `head_person_id` | `UUID` | `NULL` | — (id de `person`, sin FK entre módulos) | Responsable de la unidad (SmartSIG: `id_user_boss`) |
| `active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | — | Vigente |
| `legacy_id` | `BIGINT` | `NULL` | UK | `id_area` de SmartSIG |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

##### Tablas técnicas (script 1)

**`idempotency_keys`**, **`outbox_events`** e **`inbox_events`**: misma estructura que en las demás APIs (ADR-009, ADR-011, ADR-014; ver la solicitud de M11). Por `outbox_events` salen los eventos de `smr.platform-security.events` (por ejemplo `person.updated.v1`), las tareas de la cola de `notification` y la auditoría hacia M0 (`smr.platform-security.audit`, ADR-026). `inbox_events` registra los eventos de otras APIs que `notification` consume.

##### Módulo `access` (script 2, condicionado a ADR-029)

**`users`** — usuario de SMR (`User`; SmartSIG: `user_auth`). Su `user_id` es el `sub` del token.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `user_id` | `UUID` | `NOT NULL` | PK | Id opaco del usuario (`sub`) |
| `person_id` | `UUID` | `NOT NULL` | FK → `persons`; UK | Persona (un usuario por persona) |
| `username` | `VARCHAR(100)` | `NOT NULL` | UK; CHECK en minúsculas | Nombre de usuario para iniciar sesión |
| `email` | `VARCHAR(254)` | `NOT NULL` | — (índice; puede repetirse en el legado) | Correo de la cuenta: recibe el código y la recuperación |
| `password_hash` | `VARCHAR(255)` | `NULL` | — | Hash con prefijo del algoritmo (`{argon2}…`; `{legacy}…` si se migra el de SmartSIG, ADR-029 §3.6). Vacío mientras el usuario no define su contraseña |
| `password_changed_at` | `TIMESTAMPTZ` | `NULL` | — | Último cambio de contraseña |
| `status` | `VARCHAR(10)` | `NOT NULL DEFAULT 'ACTIVE'` | CHECK `IN ('ACTIVE','LOCKED','INACTIVE')` | Estado (`LOCKED` = bloqueo por un administrador) |
| `failed_login_attempts` | `SMALLINT` | `NOT NULL DEFAULT 0` | CHECK `>= 0` | Fallos seguidos de contraseña |
| `locked_until` | `TIMESTAMPTZ` | `NULL` | — | Bloqueo temporal progresivo tras fallos (ADR-029 §3.8, R2) |
| `organizational_unit_id` | `UUID` | `NULL` | FK → `organizational_units` | Unidad orgánica del personal de PROCIENCIA |
| `last_login_at` | `TIMESTAMPTZ` | `NULL` | — | Último ingreso correcto |
| `legacy_id` | `BIGINT` | `NULL` | UK | `id_user_auth` de SmartSIG |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`roles`** — rol global de SMR (`Role`), código `smr-<role>`.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `role_id` | `UUID` | `NOT NULL` | PK | Id |
| `code` | `VARCHAR(64)` | `NOT NULL` | UK; CHECK `~ '^smr-[a-z0-9-]+$'` | Código que viaja en el claim `roles` |
| `name` | `VARCHAR(200)` | `NOT NULL` | — | Nombre en español |
| `description` | `VARCHAR(1000)` | `NULL` | — | Descripción |
| `active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | — | Vigente |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`user_roles`** — roles de cada usuario (varios por usuario).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `user_id` | `UUID` | `NOT NULL` | PK `(user_id, role_id)`; FK → `users` | Usuario |
| `role_id` | `UUID` | `NOT NULL` | PK; FK → `roles` | Rol |
| `assigned_by` | `VARCHAR(128)` | `NOT NULL` | — | Id opaco de quien lo asignó |
| `assigned_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Cuándo |

**`menu_items`** — opción de menú de la única aplicación (`MenuItem`). Solo muestra; no autoriza.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `menu_item_id` | `UUID` | `NOT NULL` | PK | Id |
| `parent_menu_item_id` | `UUID` | `NULL` | FK → `menu_items` | Opción padre |
| `code` | `VARCHAR(64)` | `NOT NULL` | UK | Código estable |
| `name` | `VARCHAR(200)` | `NOT NULL` | — | Texto que se muestra |
| `route` | `VARCHAR(255)` | `NULL` | — | Ruta del frontend (vacía en las carpetas) |
| `icon` | `VARCHAR(64)` | `NULL` | — | Ícono |
| `sort_order` | `INTEGER` | `NOT NULL DEFAULT 0` | — | Orden entre hermanas |
| `active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | — | Vigente |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Fechas |
| `version` | `BIGINT` | `NOT NULL DEFAULT 1` | — | Bloqueo optimista |

**`role_menu_items`** — opciones que ve cada rol. No hay menú asignado directo al usuario.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `role_id` | `UUID` | `NOT NULL` | PK `(role_id, menu_item_id)`; FK → `roles` | Rol |
| `menu_item_id` | `UUID` | `NOT NULL` | PK; FK → `menu_items` | Opción |
| `assigned_by` | `VARCHAR(128)` | `NOT NULL` | — | Id opaco de quien la asignó |
| `assigned_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Cuándo |

**`user_sessions`** — sesión vigente (`UserSession`, `sid`). Guarda solo las vigentes, para cerrarlas: al cerrar sesión, revocarla o vencer, la fila se borra. No es el registro de auditoría (va al logger `AUDIT`, ADR-029 §3.7).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `session_id` | `UUID` | `NOT NULL` | PK | `sid` del token |
| `user_id` | `UUID` | `NOT NULL` | FK → `users` | Usuario |
| `trusted_device_id` | `UUID` | `NULL` | FK → `trusted_devices` (`ON DELETE SET NULL`) | Equipo confiable con que entró, si lo hubo |
| `user_agent` | `VARCHAR(512)` | `NULL` | — | Navegador, para que el usuario reconozca la sesión |
| `ip_address` | `INET` | `NULL` | — | IP de inicio |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Inicio |
| `last_refreshed_at` | `TIMESTAMPTZ` | `NULL` | — | Última renovación |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | CHECK `> created_at` | Vencimiento de la sesión (propuesta 30 días; por confirmar con PROCIENCIA) |

**`session_refresh_tokens`** — hash de cada token de renovación emitido en la sesión. Uno vigente (`rotated_at` vacío); los rotados se conservan mientras viva la sesión para detectar su reuso, que revoca la sesión (ADR-029 §3.8, R4). **Nunca se guarda el token.**

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `token_hash` | `CHAR(64)` | `NOT NULL` | PK | SHA-256 del token en hexadecimal |
| `session_id` | `UUID` | `NOT NULL` | FK → `user_sessions` (`ON DELETE CASCADE`); UK parcial: uno vigente por sesión | Sesión |
| `issued_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Emisión |
| `rotated_at` | `TIMESTAMPTZ` | `NULL` | — | Cuándo se usó y se reemplazó |

**`trusted_devices`** — equipo confiable que omite el código durante un plazo (`TrustedDevice`; SmartSIG: `user_dispositivo_seguro`).

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `trusted_device_id` | `UUID` | `NOT NULL` | PK | Id (el usuario lo ve y lo quita) |
| `user_id` | `UUID` | `NOT NULL` | FK → `users` | Usuario |
| `device_token_hash` | `CHAR(64)` | `NOT NULL` | UK | SHA-256 del token guardado en el navegador |
| `user_agent` | `VARCHAR(512)` | `NULL` | — | Navegador |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Registro |
| `last_used_at` | `TIMESTAMPTZ` | `NULL` | — | Último uso |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | CHECK `> created_at` | Vencimiento (plazo por confirmar con PROCIENCIA; SmartSIG 15 días) |

**`login_challenges`** — código del segundo factor pendiente de un inicio de sesión. Uno por usuario: un código nuevo reemplaza al anterior. Se borra al validarlo, al bloquearse o al vencer.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `login_challenge_id` | `UUID` | `NOT NULL` | PK | Id opaco que recibe el navegador entre la contraseña y el código |
| `user_id` | `UUID` | `NOT NULL` | FK → `users`; UK | Usuario (uno pendiente por usuario) |
| `code_hash` | `VARCHAR(255)` | `NOT NULL` | — | Hash del código de 6 dígitos; el código nunca se guarda |
| `failed_attempts` | `SMALLINT` | `NOT NULL DEFAULT 0` | CHECK `BETWEEN 0 AND 5` | Intentos fallidos (bloqueo a los 5) |
| `ip_address` | `INET` | `NULL` | — | IP del inicio de sesión |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Emisión |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | CHECK `> created_at` | Vencimiento (15 minutos) |

**`password_reset_tokens`** — enlace de un solo uso para definir o recuperar la contraseña. Solo el hash.

| Columna | Tipo de Dato Sugerido | Nulabilidad / Default | Restricciones | Descripción Funcional (Español) |
| :-- | :-- | :-- | :-- | :-- |
| `token_hash` | `CHAR(64)` | `NOT NULL` | PK | SHA-256 del token |
| `user_id` | `UUID` | `NOT NULL` | FK → `users` | Usuario |
| `purpose` | `VARCHAR(10)` | `NOT NULL` | CHECK `IN ('ACTIVATION','RECOVERY')` | Definir la primera contraseña o recuperarla |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT now()` | — | Emisión |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` | CHECK `> created_at` | Vencimiento |
| `consumed_at` | `TIMESTAMPTZ` | `NULL` | — | Cuándo se usó |

**Índices** (además de PK, UK y FK):

| Índice | Tabla y columnas | Uso |
| :-- | :-- | :-- |
| `uk_persons_document_active` | `persons (document_type_code, document_number) WHERE status = 'ACTIVE'` (único) | Cero documentos repetidos entre personas activas |
| `ix_persons_document_number` | `persons (document_number)` | Búsqueda por número |
| `uk_person_contacts_primary` | `person_contacts (person_id, contact_type) WHERE is_primary` (único) | Un principal por tipo |
| `ix_person_contacts_person_id` | `person_contacts (person_id)` | FK |
| `ix_institutions_tax_id` | `institutions (tax_id) WHERE tax_id IS NOT NULL` | Búsqueda por RUC |
| `ix_bank_account_details_person` | `bank_account_details (holder_person_id) WHERE holder_person_id IS NOT NULL` | Cuentas de una persona |
| `ix_bank_account_details_institution` | `bank_account_details (holder_institution_id) WHERE holder_institution_id IS NOT NULL` | Cuentas de una institución |
| `ix_catalog_items_parent` | `catalog_items (parent_catalog_item_id) WHERE parent_catalog_item_id IS NOT NULL` | Hijos (ubigeo) |
| `ix_notifications_recipient_unread` | `notifications (recipient_person_id, created_at DESC) WHERE read_at IS NULL` | Avisos sin leer |
| `ix_notifications_expires_at` | `notifications (expires_at) WHERE expires_at IS NOT NULL` | Limpieza |
| `ix_organizational_units_parent` | `organizational_units (parent_organizational_unit_id)` | Jerarquía |
| `ix_idempotency_keys_expires_at` | `idempotency_keys (expires_at)` | Limpieza |
| `ix_outbox_events_pending` | `outbox_events (next_attempt_at) WHERE status = 'PENDING'` | Sondeo del relay (ADR-011) |
| `ix_outbox_events_published_at` | `outbox_events (published_at) WHERE status = 'PUBLISHED'` | Limpieza a 7 días (ADR-014) |
| `ix_inbox_events_processed_at` | `inbox_events (processed_at)` | Limpieza a 30 días (ADR-014) |
| `ix_users_email` | `users (lower(email))` | Recuperación de contraseña |
| `ix_user_roles_role_id` | `user_roles (role_id)` | Usuarios de un rol (revisión de privilegios) |
| `ix_role_menu_items_menu_item_id` | `role_menu_items (menu_item_id)` | FK |
| `ix_menu_items_parent` | `menu_items (parent_menu_item_id)` | Árbol |
| `ix_user_sessions_user_id` | `user_sessions (user_id)` | Sesiones de un usuario (cerrar todas) |
| `ix_user_sessions_expires_at` | `user_sessions (expires_at)` | Limpieza |
| `uk_session_refresh_tokens_current` | `session_refresh_tokens (session_id) WHERE rotated_at IS NULL` (único) | Un token vigente por sesión |
| `ix_trusted_devices_user_id` | `trusted_devices (user_id)` | Equipos de un usuario |
| `ix_trusted_devices_expires_at` | `trusted_devices (expires_at)` | Limpieza |
| `ix_login_challenges_expires_at` | `login_challenges (expires_at)` | Limpieza |
| `ix_password_reset_tokens_user_id` | `password_reset_tokens (user_id)` | Anular los anteriores |
| `ix_password_reset_tokens_expires_at` | `password_reset_tokens (expires_at)` | Limpieza |

#### B. Vistas de Lectura

No se requieren.

#### C. Procedimientos Almacenados o Funciones

No se requieren. Sin triggers: la auditoría la arma el backend y la envía a M0 por el outbox (ADR-026). Los contadores de intentos por IP y por cuenta van en Redis (ADR-004), no en tablas.

### 3. Permisos Requeridos

Nombre del rol propuesto: `svc_m01_security` (el DBA lo ajusta a su convención). Ninguna otra API recibe permisos sobre `ssg_security`: consultan por el contrato REST de M01 o por sus eventos.

| Objeto | Permisos |
| :-- | :-- |
| Esquema `ssg_security` | `USAGE` |
| `persons`, `institutions`, `bank_account_details`, `catalog_types`, `catalog_items`, `message_templates`, `organizational_units` | `SELECT`, `INSERT`, `UPDATE` (sin `DELETE`: se desactivan con `status` o `active`) |
| `person_contacts`, `person_identity_documents` | `SELECT`, `INSERT`, `UPDATE`, `DELETE` (correcciones de contacto) |
| `notifications` | `SELECT`, `INSERT`, `UPDATE`, `DELETE` (lectura y limpieza de vencidos) |
| `idempotency_keys`, `outbox_events`, `inbox_events` | `SELECT`, `INSERT`, `UPDATE`, `DELETE` (limpieza en lotes, ADR-012 y ADR-014) |
| Script 2: `users`, `roles`, `menu_items` | `SELECT`, `INSERT`, `UPDATE` (sin `DELETE`: se desactivan) |
| Script 2: `user_roles`, `role_menu_items` | `SELECT`, `INSERT`, `DELETE` (asignar y quitar) |
| Script 2: `user_sessions`, `session_refresh_tokens`, `trusted_devices`, `login_challenges`, `password_reset_tokens` | `SELECT`, `INSERT`, `UPDATE`, `DELETE` (estado efímero: se borra al cerrar o vencer) |

No necesita `shedlock`: sus tareas programadas (limpieza de sesiones, códigos, tokens, avisos, outbox e inbox) son de nivel 1 (ADR-012), con borrado condicional en lotes.

### 4. Contrato Esperado por el Mapper MyBatis

- `SELECT` con columnas explícitas y `<resultMap>`; `JSONB` e `INET` con `TypeHandler`.
- Cambios de agregados con `UPDATE … SET …, version = version + 1 WHERE <id> = #{id} AND version = #{expectedVersion}` (`409` si no afecta filas).
- Inicio de sesión: `SELECT` de `users` por `username`; fallo con `UPDATE users SET failed_login_attempts = failed_login_attempts + 1, locked_until = #{until} WHERE user_id = #{id}`.
- Código del segundo factor: `INSERT … ON CONFLICT (user_id) DO UPDATE` (el nuevo anula el anterior); intento fallido con `UPDATE … SET failed_attempts = failed_attempts + 1 WHERE login_challenge_id = #{id} AND expires_at > now() AND failed_attempts < 5`; validación correcta con `DELETE … RETURNING`.
- Renovación (rotación atómica, en una transacción): `UPDATE session_refresh_tokens SET rotated_at = now() WHERE token_hash = #{hash} AND rotated_at IS NULL RETURNING session_id`; si no afecta filas y el hash existe ya rotado, `DELETE FROM user_sessions WHERE session_id = …` (reuso: revoca la sesión); luego `INSERT` del nuevo hash.
- Cerrar sesión, cambio de contraseña o desactivación: `DELETE FROM user_sessions WHERE session_id = …` o `WHERE user_id = …` (los tokens de renovación se borran en cascada).
- Menú: `SELECT DISTINCT` de `menu_items` unido a `role_menu_items` por los `role_id` del usuario, `active` y orden por `sort_order`.
- Relay y limpiezas: `SELECT … FOR UPDATE SKIP LOCKED` con `LIMIT` sobre los índices parciales; `DELETE … WHERE ctid IN (SELECT ctid … LIMIT n)` por lotes.
- Idempotencia, inbox y avisos: `INSERT … ON CONFLICT DO NOTHING` y lectura del registro existente.

### 5. Propuesta de Script (referencial, la ejecuta el DBA)

> _Referencial, no ejecutable por el backend. El DBA valida, ajusta a sus estándares (propietarios, ventana de mantenimiento, respaldo) y ejecuta._ PostgreSQL 17. Objetos nuevos, sin datos previos; la carga de personas, instituciones, cuentas, catálogos, plantillas, unidades y usuarios activos va por la especificación de migración de M01 (ADR-020).

**Script 1 — `person`, `catalog`, `notification`, unidades orgánicas y tablas técnicas** (no depende de ADR-029):

```sql
BEGIN;

-- 1. Esquema de M01.
CREATE SCHEMA IF NOT EXISTS ssg_security;
COMMENT ON SCHEMA ssg_security IS
  'Personas, instituciones, catálogos, notificaciones y acceso de SMR (ADR-017, ADR-029). Dueño: M01 platform-security.';

-- 2. Personas naturales.
CREATE TABLE IF NOT EXISTS ssg_security.persons (
    person_id            UUID          NOT NULL,
    document_type_code   VARCHAR(32)   NOT NULL,
    document_number      VARCHAR(20)   NOT NULL,
    paternal_surname     VARCHAR(100),
    maternal_surname     VARCHAR(100),
    given_names          VARCHAR(150)  NOT NULL,
    sex_code             VARCHAR(32),
    birth_date           DATE,
    birth_country_code   VARCHAR(32),
    birth_ubigeo_code    VARCHAR(32),
    address              VARCHAR(500),
    address_ubigeo_code  VARCHAR(32),
    domiciled            BOOLEAN,
    foreign_national     BOOLEAN       NOT NULL DEFAULT FALSE,
    tax_id               VARCHAR(11),
    dina_researcher_id   VARCHAR(32),
    orcid                VARCHAR(19),
    scopus_author_id     VARCHAR(32),
    renacyt_qualified    BOOLEAN,
    renacyt_checked_at   TIMESTAMPTZ,
    status               VARCHAR(10)   NOT NULL DEFAULT 'ACTIVE',
    legacy_id            BIGINT,
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version              BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_persons PRIMARY KEY (person_id),
    CONSTRAINT uk_persons_legacy_id UNIQUE (legacy_id),
    CONSTRAINT ck_persons_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);
COMMENT ON TABLE ssg_security.persons IS 'Persona natural (antes persona con tipo_per = N). Datos personales: solo M01 los escribe.';
COMMENT ON COLUMN ssg_security.persons.document_type_code IS 'Tipo de documento de identidad (código de catálogo).';
COMMENT ON COLUMN ssg_security.persons.document_number IS 'Número de documento normalizado.';
COMMENT ON COLUMN ssg_security.persons.foreign_national IS 'Extranjero (antes is_extranjero).';
COMMENT ON COLUMN ssg_security.persons.legacy_id IS 'id_persona de SmartSIG.';

-- 3. Contactos de la persona.
CREATE TABLE IF NOT EXISTS ssg_security.person_contacts (
    person_contact_id  UUID          NOT NULL,
    person_id          UUID          NOT NULL,
    contact_type       VARCHAR(10)   NOT NULL,
    contact_value      VARCHAR(254)  NOT NULL,
    is_primary         BOOLEAN       NOT NULL DEFAULT FALSE,
    legacy_id          BIGINT,
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_person_contacts PRIMARY KEY (person_contact_id),
    CONSTRAINT fk_person_contacts_person FOREIGN KEY (person_id) REFERENCES ssg_security.persons (person_id),
    CONSTRAINT ck_person_contacts_type CHECK (contact_type IN ('EMAIL', 'PHONE', 'MOBILE'))
);
COMMENT ON TABLE ssg_security.person_contacts IS 'Correos y teléfonos de una persona (antes persona_contacto).';

-- 4. Otros documentos de identidad.
CREATE TABLE IF NOT EXISTS ssg_security.person_identity_documents (
    person_identity_document_id  UUID          NOT NULL,
    person_id                    UUID          NOT NULL,
    document_type_code           VARCHAR(32)   NOT NULL,
    document_number              VARCHAR(20)   NOT NULL,
    legacy_id                    BIGINT,
    created_at                   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_person_identity_documents PRIMARY KEY (person_identity_document_id),
    CONSTRAINT fk_person_identity_documents_person FOREIGN KEY (person_id) REFERENCES ssg_security.persons (person_id),
    CONSTRAINT uk_person_identity_documents UNIQUE (person_id, document_type_code, document_number)
);
COMMENT ON TABLE ssg_security.person_identity_documents IS 'Otros documentos de identidad de una persona (antes persona_otro_docu).';

-- 5. Instituciones (personas jurídicas).
CREATE TABLE IF NOT EXISTS ssg_security.institutions (
    institution_id         UUID          NOT NULL,
    legal_name             VARCHAR(500)  NOT NULL,
    acronym                VARCHAR(50),
    tax_id                 VARCHAR(20),
    institution_type_code  VARCHAR(32),
    country_code           VARCHAR(32),
    ubigeo_code            VARCHAR(32),
    status                 VARCHAR(10)   NOT NULL DEFAULT 'ACTIVE',
    legacy_id              BIGINT,
    created_at             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at             TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_institutions PRIMARY KEY (institution_id),
    CONSTRAINT uk_institutions_legacy_id UNIQUE (legacy_id),
    CONSTRAINT ck_institutions_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);
COMMENT ON TABLE ssg_security.institutions IS 'Persona jurídica (antes persona con tipo_per = J).';
COMMENT ON COLUMN ssg_security.institutions.tax_id IS 'RUC o identificador tributario extranjero (sin UK: el legado tiene repetidos).';

-- 6. Datos bancarios (persona o institución).
CREATE TABLE IF NOT EXISTS ssg_security.bank_account_details (
    bank_account_details_id         UUID          NOT NULL,
    holder_person_id                UUID,
    holder_institution_id           UUID,
    bank_code                       VARCHAR(32)   NOT NULL,
    country_code                    VARCHAR(32),
    bank_city                       VARCHAR(100),
    bank_location                   VARCHAR(100),
    bank_address                    VARCHAR(300),
    branch_number                   VARCHAR(20),
    currency_code                   CHAR(3)       NOT NULL,
    account_number                  VARCHAR(34),
    interbank_code                  VARCHAR(20),
    iban                            VARCHAR(34),
    swift_code                      VARCHAR(11),
    aba_routing_number              VARCHAR(9),
    bsb_code                        VARCHAR(6),
    clabe                           VARCHAR(18),
    cbu                             VARCHAR(22),
    transit_number                  VARCHAR(9),
    intermediary_bank_code          VARCHAR(32),
    intermediary_bank_city          VARCHAR(100),
    intermediary_bank_address       VARCHAR(300),
    intermediary_aba                VARCHAR(9),
    intermediary_swift              VARCHAR(11),
    intermediary_beneficiary_swift  VARCHAR(11),
    status                          VARCHAR(10)   NOT NULL DEFAULT 'ACTIVE',
    legacy_person_id                BIGINT,
    legacy_sequence                 INTEGER,
    created_at                      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at                      TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                         BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_bank_account_details PRIMARY KEY (bank_account_details_id),
    CONSTRAINT fk_bank_account_details_person FOREIGN KEY (holder_person_id) REFERENCES ssg_security.persons (person_id),
    CONSTRAINT fk_bank_account_details_institution FOREIGN KEY (holder_institution_id) REFERENCES ssg_security.institutions (institution_id),
    CONSTRAINT uk_bank_account_details_legacy UNIQUE (legacy_person_id, legacy_sequence),
    CONSTRAINT ck_bank_account_details_holder CHECK (num_nonnulls(holder_person_id, holder_institution_id) = 1),
    CONSTRAINT ck_bank_account_details_number CHECK (num_nonnulls(account_number, interbank_code, iban) >= 1),
    CONSTRAINT ck_bank_account_details_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);
COMMENT ON TABLE ssg_security.bank_account_details IS 'Cuentas bancarias de una persona o institución (antes persona_cta_bco). Solo M01 las escribe.';
COMMENT ON COLUMN ssg_security.bank_account_details.interbank_code IS 'CCI.';
COMMENT ON COLUMN ssg_security.bank_account_details.intermediary_beneficiary_swift IS 'SWIFT de la cuenta acreditada en el banco intermediario.';
COMMENT ON COLUMN ssg_security.bank_account_details.legacy_person_id IS 'id_persona de SmartSIG (con legacy_sequence = id_corr).';

-- 7. Catálogos.
CREATE TABLE IF NOT EXISTS ssg_security.catalog_types (
    catalog_type_id  UUID          NOT NULL,
    code             VARCHAR(64)   NOT NULL,
    name             VARCHAR(200)  NOT NULL,
    hierarchical     BOOLEAN       NOT NULL DEFAULT FALSE,
    active           BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version          BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_catalog_types PRIMARY KEY (catalog_type_id),
    CONSTRAINT uk_catalog_types_code UNIQUE (code)
);
COMMENT ON TABLE ssg_security.catalog_types IS 'Tipo de catálogo (antes lista.entidad y tablas de catálogo).';

CREATE TABLE IF NOT EXISTS ssg_security.catalog_items (
    catalog_item_id         UUID          NOT NULL,
    catalog_type_id         UUID          NOT NULL,
    code                    VARCHAR(32)   NOT NULL,
    name                    VARCHAR(500)  NOT NULL,
    name_en                 VARCHAR(500),
    external_code           VARCHAR(32),
    parent_catalog_item_id  UUID,
    sort_order              INTEGER       NOT NULL DEFAULT 0,
    attributes              JSONB,
    active                  BOOLEAN       NOT NULL DEFAULT TRUE,
    legacy_id               VARCHAR(64),
    created_at              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                 BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_catalog_items PRIMARY KEY (catalog_item_id),
    CONSTRAINT fk_catalog_items_type FOREIGN KEY (catalog_type_id) REFERENCES ssg_security.catalog_types (catalog_type_id),
    CONSTRAINT fk_catalog_items_parent FOREIGN KEY (parent_catalog_item_id) REFERENCES ssg_security.catalog_items (catalog_item_id),
    CONSTRAINT uk_catalog_items_type_code UNIQUE (catalog_type_id, code)
);
COMMENT ON TABLE ssg_security.catalog_items IS 'Ítem de catálogo (antes lista, ubigeo, paises_registro, idioma, unidad_medida).';
COMMENT ON COLUMN ssg_security.catalog_items.code IS 'Código que guardan los demás módulos en sus columnas *_code.';
COMMENT ON COLUMN ssg_security.catalog_items.external_code IS 'Código oficial externo (ISO, INEI).';
COMMENT ON COLUMN ssg_security.catalog_items.attributes IS 'Datos propios del tipo; sin datos personales.';

-- 8. Plantillas y avisos.
CREATE TABLE IF NOT EXISTS ssg_security.message_templates (
    message_template_id  UUID          NOT NULL,
    code                 VARCHAR(64)   NOT NULL,
    name                 VARCHAR(200)  NOT NULL,
    channel              VARCHAR(10)   NOT NULL,
    subject              VARCHAR(500),
    body                 TEXT          NOT NULL,
    body_format          VARCHAR(10)   NOT NULL DEFAULT 'HTML',
    active               BOOLEAN       NOT NULL DEFAULT TRUE,
    legacy_id            BIGINT,
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version              BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_message_templates PRIMARY KEY (message_template_id),
    CONSTRAINT uk_message_templates_code UNIQUE (code),
    CONSTRAINT uk_message_templates_legacy_id UNIQUE (legacy_id),
    CONSTRAINT ck_message_templates_channel CHECK (channel IN ('EMAIL', 'IN_APP')),
    CONSTRAINT ck_message_templates_format CHECK (body_format IN ('HTML', 'TEXT'))
);
COMMENT ON TABLE ssg_security.message_templates IS 'Plantilla de mensaje (antes message_template).';

CREATE TABLE IF NOT EXISTS ssg_security.notifications (
    notification_id      UUID           NOT NULL,
    recipient_person_id  UUID           NOT NULL,
    message_template_id  UUID,
    title                VARCHAR(500)   NOT NULL,
    body                 TEXT           NOT NULL,
    link                 VARCHAR(1000),
    read_at              TIMESTAMPTZ,
    expires_at           TIMESTAMPTZ,
    source_event_id      UUID,
    created_at           TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT pk_notifications PRIMARY KEY (notification_id),
    CONSTRAINT fk_notifications_template FOREIGN KEY (message_template_id) REFERENCES ssg_security.message_templates (message_template_id),
    CONSTRAINT uk_notifications_source UNIQUE (source_event_id, recipient_person_id)
);
COMMENT ON TABLE ssg_security.notifications IS 'Aviso en pantalla para una persona. Los correos no se guardan aquí; el código del segundo factor nunca.';
COMMENT ON COLUMN ssg_security.notifications.recipient_person_id IS 'PersonId destinatario (sin FK entre módulos).';

-- 9. Unidades orgánicas.
CREATE TABLE IF NOT EXISTS ssg_security.organizational_units (
    organizational_unit_id         UUID          NOT NULL,
    parent_organizational_unit_id  UUID,
    code                           VARCHAR(32),
    name                           VARCHAR(300)  NOT NULL,
    head_person_id                 UUID,
    active                         BOOLEAN       NOT NULL DEFAULT TRUE,
    legacy_id                      BIGINT,
    created_at                     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at                     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                        BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_organizational_units PRIMARY KEY (organizational_unit_id),
    CONSTRAINT fk_organizational_units_parent FOREIGN KEY (parent_organizational_unit_id)
        REFERENCES ssg_security.organizational_units (organizational_unit_id),
    CONSTRAINT uk_organizational_units_code UNIQUE (code),
    CONSTRAINT uk_organizational_units_legacy_id UNIQUE (legacy_id)
);
COMMENT ON TABLE ssg_security.organizational_units IS 'Unidad orgánica de PROCIENCIA (antes area).';
COMMENT ON COLUMN ssg_security.organizational_units.head_person_id IS 'PersonId del responsable (antes id_user_boss; sin FK entre módulos).';

-- 10. Claves de idempotencia (ADR-009).
CREATE TABLE IF NOT EXISTS ssg_security.idempotency_keys (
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
COMMENT ON TABLE ssg_security.idempotency_keys IS 'Claves Idempotency-Key de los POST críticos (ADR-009).';

-- 11. Outbox (ADR-011): eventos, tareas de notificación y auditoría hacia M0.
CREATE TABLE IF NOT EXISTS ssg_security.outbox_events (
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
COMMENT ON TABLE ssg_security.outbox_events IS 'Mensajes a publicar en RabbitMQ, escritos en la transacción del cambio (ADR-011).';

-- 12. Inbox (ADR-010, ADR-014).
CREATE TABLE IF NOT EXISTS ssg_security.inbox_events (
    consumer      VARCHAR(128)  NOT NULL,
    event_id      UUID          NOT NULL,
    event_type    VARCHAR(128)  NOT NULL,
    processed_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_inbox_events PRIMARY KEY (consumer, event_id)
);
COMMENT ON TABLE ssg_security.inbox_events IS 'Mensajes ya procesados por consumidor; sin cuerpo (ADR-014).';

-- 13. Índices.
CREATE UNIQUE INDEX IF NOT EXISTS uk_persons_document_active
    ON ssg_security.persons (document_type_code, document_number) WHERE status = 'ACTIVE';
CREATE INDEX IF NOT EXISTS ix_persons_document_number ON ssg_security.persons (document_number);
CREATE UNIQUE INDEX IF NOT EXISTS uk_person_contacts_primary
    ON ssg_security.person_contacts (person_id, contact_type) WHERE is_primary;
CREATE INDEX IF NOT EXISTS ix_person_contacts_person_id ON ssg_security.person_contacts (person_id);
CREATE INDEX IF NOT EXISTS ix_institutions_tax_id ON ssg_security.institutions (tax_id) WHERE tax_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_bank_account_details_person
    ON ssg_security.bank_account_details (holder_person_id) WHERE holder_person_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_bank_account_details_institution
    ON ssg_security.bank_account_details (holder_institution_id) WHERE holder_institution_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_catalog_items_parent
    ON ssg_security.catalog_items (parent_catalog_item_id) WHERE parent_catalog_item_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_notifications_recipient_unread
    ON ssg_security.notifications (recipient_person_id, created_at DESC) WHERE read_at IS NULL;
CREATE INDEX IF NOT EXISTS ix_notifications_expires_at
    ON ssg_security.notifications (expires_at) WHERE expires_at IS NOT NULL;
CREATE INDEX IF NOT EXISTS ix_organizational_units_parent
    ON ssg_security.organizational_units (parent_organizational_unit_id);
CREATE INDEX IF NOT EXISTS ix_idempotency_keys_expires_at ON ssg_security.idempotency_keys (expires_at);
CREATE INDEX IF NOT EXISTS ix_outbox_events_pending
    ON ssg_security.outbox_events (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS ix_outbox_events_published_at
    ON ssg_security.outbox_events (published_at) WHERE status = 'PUBLISHED';
CREATE INDEX IF NOT EXISTS ix_inbox_events_processed_at ON ssg_security.inbox_events (processed_at);

-- 14. Permisos mínimos del rol de aplicación de M01 (crear el rol si no existe, con la convención del DBA).
REVOKE ALL ON SCHEMA ssg_security FROM PUBLIC;
GRANT USAGE ON SCHEMA ssg_security TO svc_m01_security;
GRANT SELECT, INSERT, UPDATE ON
    ssg_security.persons,
    ssg_security.institutions,
    ssg_security.bank_account_details,
    ssg_security.catalog_types,
    ssg_security.catalog_items,
    ssg_security.message_templates,
    ssg_security.organizational_units
    TO svc_m01_security;
GRANT SELECT, INSERT, UPDATE, DELETE ON
    ssg_security.person_contacts,
    ssg_security.person_identity_documents,
    ssg_security.notifications,
    ssg_security.idempotency_keys,
    ssg_security.outbox_events,
    ssg_security.inbox_events
    TO svc_m01_security;

COMMIT;
```

**Script 2 — usuarios, sesiones, roles y menús** (ejecutar cuando ADR-029 se acepte; requiere el script 1):

```sql
BEGIN;

-- 1. Usuarios.
CREATE TABLE IF NOT EXISTS ssg_security.users (
    user_id                 UUID          NOT NULL,
    person_id               UUID          NOT NULL,
    username                VARCHAR(100)  NOT NULL,
    email                   VARCHAR(254)  NOT NULL,
    password_hash           VARCHAR(255),
    password_changed_at     TIMESTAMPTZ,
    status                  VARCHAR(10)   NOT NULL DEFAULT 'ACTIVE',
    failed_login_attempts   SMALLINT      NOT NULL DEFAULT 0,
    locked_until            TIMESTAMPTZ,
    organizational_unit_id  UUID,
    last_login_at           TIMESTAMPTZ,
    legacy_id               BIGINT,
    created_at              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version                 BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_users PRIMARY KEY (user_id),
    CONSTRAINT fk_users_person FOREIGN KEY (person_id) REFERENCES ssg_security.persons (person_id),
    CONSTRAINT fk_users_organizational_unit FOREIGN KEY (organizational_unit_id)
        REFERENCES ssg_security.organizational_units (organizational_unit_id),
    CONSTRAINT uk_users_person_id UNIQUE (person_id),
    CONSTRAINT uk_users_username UNIQUE (username),
    CONSTRAINT uk_users_legacy_id UNIQUE (legacy_id),
    CONSTRAINT ck_users_username_lower CHECK (username = lower(username)),
    CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'LOCKED', 'INACTIVE')),
    CONSTRAINT ck_users_failed_attempts CHECK (failed_login_attempts >= 0)
);
COMMENT ON TABLE ssg_security.users IS 'Usuario de SMR; user_id es el sub del token (ADR-029). Antes user_auth.';
COMMENT ON COLUMN ssg_security.users.email IS 'Correo de la cuenta: código del segundo factor y recuperación.';
COMMENT ON COLUMN ssg_security.users.password_hash IS 'Hash con prefijo del algoritmo ({argon2}, {legacy}); nulo hasta que el usuario define su contraseña.';
COMMENT ON COLUMN ssg_security.users.locked_until IS 'Bloqueo temporal progresivo tras intentos fallidos.';
COMMENT ON COLUMN ssg_security.users.legacy_id IS 'id_user_auth de SmartSIG.';

-- 2. Roles y asignaciones.
CREATE TABLE IF NOT EXISTS ssg_security.roles (
    role_id      UUID           NOT NULL,
    code         VARCHAR(64)    NOT NULL,
    name         VARCHAR(200)   NOT NULL,
    description  VARCHAR(1000),
    active       BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ    NOT NULL DEFAULT now(),
    version      BIGINT         NOT NULL DEFAULT 1,
    CONSTRAINT pk_roles PRIMARY KEY (role_id),
    CONSTRAINT uk_roles_code UNIQUE (code),
    CONSTRAINT ck_roles_code CHECK (code ~ '^smr-[a-z0-9-]+$')
);
COMMENT ON TABLE ssg_security.roles IS 'Rol global de SMR (smr-<role>); viaja en el claim roles del token.';

CREATE TABLE IF NOT EXISTS ssg_security.user_roles (
    user_id      UUID          NOT NULL,
    role_id      UUID          NOT NULL,
    assigned_by  VARCHAR(128)  NOT NULL,
    assigned_at  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_user_roles PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES ssg_security.users (user_id),
    CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES ssg_security.roles (role_id)
);
COMMENT ON TABLE ssg_security.user_roles IS 'Roles de cada usuario (varios por usuario).';

-- 3. Menú por rol.
CREATE TABLE IF NOT EXISTS ssg_security.menu_items (
    menu_item_id         UUID          NOT NULL,
    parent_menu_item_id  UUID,
    code                 VARCHAR(64)   NOT NULL,
    name                 VARCHAR(200)  NOT NULL,
    route                VARCHAR(255),
    icon                 VARCHAR(64),
    sort_order           INTEGER       NOT NULL DEFAULT 0,
    active               BOOLEAN       NOT NULL DEFAULT TRUE,
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version              BIGINT        NOT NULL DEFAULT 1,
    CONSTRAINT pk_menu_items PRIMARY KEY (menu_item_id),
    CONSTRAINT fk_menu_items_parent FOREIGN KEY (parent_menu_item_id) REFERENCES ssg_security.menu_items (menu_item_id),
    CONSTRAINT uk_menu_items_code UNIQUE (code)
);
COMMENT ON TABLE ssg_security.menu_items IS 'Opción de menú de la única aplicación; solo muestra, no autoriza.';

CREATE TABLE IF NOT EXISTS ssg_security.role_menu_items (
    role_id       UUID          NOT NULL,
    menu_item_id  UUID          NOT NULL,
    assigned_by   VARCHAR(128)  NOT NULL,
    assigned_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_role_menu_items PRIMARY KEY (role_id, menu_item_id),
    CONSTRAINT fk_role_menu_items_role FOREIGN KEY (role_id) REFERENCES ssg_security.roles (role_id),
    CONSTRAINT fk_role_menu_items_menu_item FOREIGN KEY (menu_item_id) REFERENCES ssg_security.menu_items (menu_item_id)
);
COMMENT ON TABLE ssg_security.role_menu_items IS 'Opciones de menú que ve cada rol; no hay menú por usuario.';

-- 4. Equipos confiables (antes de las sesiones, que los referencian).
CREATE TABLE IF NOT EXISTS ssg_security.trusted_devices (
    trusted_device_id  UUID          NOT NULL,
    user_id            UUID          NOT NULL,
    device_token_hash  CHAR(64)      NOT NULL,
    user_agent         VARCHAR(512),
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    last_used_at       TIMESTAMPTZ,
    expires_at         TIMESTAMPTZ   NOT NULL,
    CONSTRAINT pk_trusted_devices PRIMARY KEY (trusted_device_id),
    CONSTRAINT fk_trusted_devices_user FOREIGN KEY (user_id) REFERENCES ssg_security.users (user_id),
    CONSTRAINT uk_trusted_devices_token_hash UNIQUE (device_token_hash),
    CONSTRAINT ck_trusted_devices_expires CHECK (expires_at > created_at)
);
COMMENT ON TABLE ssg_security.trusted_devices IS 'Equipo confiable: omite el código durante un plazo; solo el hash del token (antes user_dispositivo_seguro).';

-- 5. Sesiones vigentes y sus tokens de renovación (solo hash).
CREATE TABLE IF NOT EXISTS ssg_security.user_sessions (
    session_id         UUID          NOT NULL,
    user_id            UUID          NOT NULL,
    trusted_device_id  UUID,
    user_agent         VARCHAR(512),
    ip_address         INET,
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    last_refreshed_at  TIMESTAMPTZ,
    expires_at         TIMESTAMPTZ   NOT NULL,
    CONSTRAINT pk_user_sessions PRIMARY KEY (session_id),
    CONSTRAINT fk_user_sessions_user FOREIGN KEY (user_id) REFERENCES ssg_security.users (user_id),
    CONSTRAINT fk_user_sessions_trusted_device FOREIGN KEY (trusted_device_id)
        REFERENCES ssg_security.trusted_devices (trusted_device_id) ON DELETE SET NULL,
    CONSTRAINT ck_user_sessions_expires CHECK (expires_at > created_at)
);
COMMENT ON TABLE ssg_security.user_sessions IS 'Sesiones vigentes (sid); se borran al cerrar, revocar o vencer. No es el registro de auditoría.';

CREATE TABLE IF NOT EXISTS ssg_security.session_refresh_tokens (
    token_hash  CHAR(64)      NOT NULL,
    session_id  UUID          NOT NULL,
    issued_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    rotated_at  TIMESTAMPTZ,
    CONSTRAINT pk_session_refresh_tokens PRIMARY KEY (token_hash),
    CONSTRAINT fk_session_refresh_tokens_session FOREIGN KEY (session_id)
        REFERENCES ssg_security.user_sessions (session_id) ON DELETE CASCADE
);
COMMENT ON TABLE ssg_security.session_refresh_tokens IS
  'Hash de los tokens de renovación de una sesión; reusar uno rotado revoca la sesión. El token nunca se guarda.';

-- 6. Código del segundo factor pendiente (uno por usuario).
CREATE TABLE IF NOT EXISTS ssg_security.login_challenges (
    login_challenge_id  UUID          NOT NULL,
    user_id             UUID          NOT NULL,
    code_hash           VARCHAR(255)  NOT NULL,
    failed_attempts     SMALLINT      NOT NULL DEFAULT 0,
    ip_address          INET,
    created_at          TIMESTAMPTZ   NOT NULL DEFAULT now(),
    expires_at          TIMESTAMPTZ   NOT NULL,
    CONSTRAINT pk_login_challenges PRIMARY KEY (login_challenge_id),
    CONSTRAINT fk_login_challenges_user FOREIGN KEY (user_id) REFERENCES ssg_security.users (user_id),
    CONSTRAINT uk_login_challenges_user_id UNIQUE (user_id),
    CONSTRAINT ck_login_challenges_attempts CHECK (failed_attempts BETWEEN 0 AND 5),
    CONSTRAINT ck_login_challenges_expires CHECK (expires_at > created_at)
);
COMMENT ON TABLE ssg_security.login_challenges IS 'Código del segundo factor pendiente: solo su hash; uno por usuario, 15 min, 5 intentos.';

-- 7. Enlaces para definir o recuperar la contraseña (solo hash).
CREATE TABLE IF NOT EXISTS ssg_security.password_reset_tokens (
    token_hash   CHAR(64)      NOT NULL,
    user_id      UUID          NOT NULL,
    purpose      VARCHAR(10)   NOT NULL,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now(),
    expires_at   TIMESTAMPTZ   NOT NULL,
    consumed_at  TIMESTAMPTZ,
    CONSTRAINT pk_password_reset_tokens PRIMARY KEY (token_hash),
    CONSTRAINT fk_password_reset_tokens_user FOREIGN KEY (user_id) REFERENCES ssg_security.users (user_id),
    CONSTRAINT ck_password_reset_tokens_purpose CHECK (purpose IN ('ACTIVATION', 'RECOVERY')),
    CONSTRAINT ck_password_reset_tokens_expires CHECK (expires_at > created_at)
);
COMMENT ON TABLE ssg_security.password_reset_tokens IS 'Enlace de un solo uso para definir (ACTIVATION) o recuperar (RECOVERY) la contraseña; solo el hash.';

-- 8. Índices.
CREATE INDEX IF NOT EXISTS ix_users_email ON ssg_security.users (lower(email));
CREATE INDEX IF NOT EXISTS ix_user_roles_role_id ON ssg_security.user_roles (role_id);
CREATE INDEX IF NOT EXISTS ix_role_menu_items_menu_item_id ON ssg_security.role_menu_items (menu_item_id);
CREATE INDEX IF NOT EXISTS ix_menu_items_parent ON ssg_security.menu_items (parent_menu_item_id);
CREATE INDEX IF NOT EXISTS ix_user_sessions_user_id ON ssg_security.user_sessions (user_id);
CREATE INDEX IF NOT EXISTS ix_user_sessions_expires_at ON ssg_security.user_sessions (expires_at);
CREATE UNIQUE INDEX IF NOT EXISTS uk_session_refresh_tokens_current
    ON ssg_security.session_refresh_tokens (session_id) WHERE rotated_at IS NULL;
CREATE INDEX IF NOT EXISTS ix_trusted_devices_user_id ON ssg_security.trusted_devices (user_id);
CREATE INDEX IF NOT EXISTS ix_trusted_devices_expires_at ON ssg_security.trusted_devices (expires_at);
CREATE INDEX IF NOT EXISTS ix_login_challenges_expires_at ON ssg_security.login_challenges (expires_at);
CREATE INDEX IF NOT EXISTS ix_password_reset_tokens_user_id ON ssg_security.password_reset_tokens (user_id);
CREATE INDEX IF NOT EXISTS ix_password_reset_tokens_expires_at ON ssg_security.password_reset_tokens (expires_at);

-- 9. Permisos del rol de aplicación de M01.
GRANT SELECT, INSERT, UPDATE ON
    ssg_security.users,
    ssg_security.roles,
    ssg_security.menu_items
    TO svc_m01_security;
GRANT SELECT, INSERT, DELETE ON
    ssg_security.user_roles,
    ssg_security.role_menu_items
    TO svc_m01_security;
GRANT SELECT, INSERT, UPDATE, DELETE ON
    ssg_security.user_sessions,
    ssg_security.session_refresh_tokens,
    ssg_security.trusted_devices,
    ssg_security.login_challenges,
    ssg_security.password_reset_tokens
    TO svc_m01_security;

COMMIT;
```

**Verificación posterior (solo lectura):**

```sql
-- Tablas creadas (13 tras el script 1; 23 tras el script 2).
SELECT table_name FROM information_schema.tables
WHERE table_schema = 'ssg_security' ORDER BY table_name;

-- Restricciones por tabla.
SELECT conrelid::regclass AS table_name, conname, contype
FROM pg_constraint
WHERE connamespace = 'ssg_security'::regnamespace
ORDER BY 1, 2;

-- Índices.
SELECT tablename, indexname FROM pg_indexes
WHERE schemaname = 'ssg_security' ORDER BY tablename, indexname;

-- Permisos: solo el rol de M01.
SELECT grantee, table_name, privilege_type
FROM information_schema.role_table_grants
WHERE table_schema = 'ssg_security'
ORDER BY grantee, table_name, privilege_type;
```

**Reversión** (solo antes de cargar datos; después se corrige con un cambio nuevo):

```sql
-- Script 2.
BEGIN;
DROP TABLE IF EXISTS ssg_security.password_reset_tokens;
DROP TABLE IF EXISTS ssg_security.login_challenges;
DROP TABLE IF EXISTS ssg_security.session_refresh_tokens;
DROP TABLE IF EXISTS ssg_security.user_sessions;
DROP TABLE IF EXISTS ssg_security.trusted_devices;
DROP TABLE IF EXISTS ssg_security.role_menu_items;
DROP TABLE IF EXISTS ssg_security.menu_items;
DROP TABLE IF EXISTS ssg_security.user_roles;
DROP TABLE IF EXISTS ssg_security.roles;
DROP TABLE IF EXISTS ssg_security.users;
COMMIT;

-- Script 1.
BEGIN;
DROP TABLE IF EXISTS ssg_security.inbox_events;
DROP TABLE IF EXISTS ssg_security.outbox_events;
DROP TABLE IF EXISTS ssg_security.idempotency_keys;
DROP TABLE IF EXISTS ssg_security.organizational_units;
DROP TABLE IF EXISTS ssg_security.notifications;
DROP TABLE IF EXISTS ssg_security.message_templates;
DROP TABLE IF EXISTS ssg_security.catalog_items;
DROP TABLE IF EXISTS ssg_security.catalog_types;
DROP TABLE IF EXISTS ssg_security.bank_account_details;
DROP TABLE IF EXISTS ssg_security.institutions;
DROP TABLE IF EXISTS ssg_security.person_identity_documents;
DROP TABLE IF EXISTS ssg_security.person_contacts;
DROP TABLE IF EXISTS ssg_security.persons;
DROP SCHEMA IF EXISTS ssg_security;
COMMIT;
```

**Consideraciones:**

- **Permisos:** ningún `GRANT` a los roles de las demás APIs. Las demás APIs obtienen personas, catálogos y cuentas por el contrato de M01 (ADR-017 §3.4).
- **Datos personales y sensibles:** `persons`, `person_contacts`, `person_identity_documents`, `bank_account_details` y `users.email` son datos personales. Se propone cifrado en reposo de la instancia (KMS), sin cifrado por columna. Si el DBA o seguridad piden cifrar por columna los números de cuenta, se revisa esta solicitud. Los cambios de estos agregados se auditan en M0 con los valores enmascarados (ADR-026).
- **Secretos:** contraseñas, códigos del segundo factor, tokens de renovación, de equipo confiable y de recuperación se guardan **solo como hash**. Nada de esto se copia de SmartSIG salvo, si se elige la opción a) de ADR-029 §3.6, el hash de la contraseña con prefijo `{legacy}`.
- **Migración (ADR-020):** los scripts de carga los escribe y ejecuta el DBA según [`docs/migracion/m01-platform-security.md`](../../../docs/migracion/m01-platform-security.md). Volumen aproximado: 35 000 personas, 12 800 instituciones, 73 300 contactos, 3 200 cuentas tras descartar las vacías, 3 000 ítems de catálogo más 6 400 de ubigeo, 523 plantillas y 49 unidades. Los usuarios activos se cargan al corte. **No se migran** roles, menús, sesiones, equipos confiables ni avisos. Conviene crear los índices después de la carga masiva.
- **Sin borrado físico** de personas, instituciones, cuentas, catálogos, plantillas, usuarios, roles ni menús: se desactivan. Sesiones, códigos, tokens y avisos vencidos sí se borran.
- **Bloqueos:** objetos nuevos, sin consumidores; no hay tiempo de bloqueo relevante.

**Por confirmar (no cambian el script hasta que se decidan):**

- **ADR-029 propuesto:** si infraestructura no confirma que M01 emite el token, el script 2 se revisa antes de ejecutarse.
- **Inicio de sesión con CTI Vitae:** pendiente. Si se adopta, `users` necesitaría registrar el método de ingreso (por ejemplo `login_method`) y permitir cuentas sin contraseña de forma permanente. Hoy `password_hash` es nulo solo hasta que el usuario define su contraseña.
- **Un usuario por persona** (`uk_users_person_id`): supuesto vigente; se revisa si se decide que una persona tiene dos cuentas con distintas formas de ingreso.
- **Cómo M02 identifica a la persona del usuario** (`personId` en el token o `userId` en M02) y **cómo se crea el usuario del evaluador**: no cambian estas tablas.
- **Plazos de PROCIENCIA:** sesión (propuesta 30 días) y equipo confiable (SmartSIG 15 días). Van en `@ConfigurationProperties`, no en la base.
- **Tablas por revisar de la migración** (`persona_integrante`, `user_auth_alias`, `org_position`, `message_field`, `message_attachment`, `message_template_recipient`, vocabulario de PeruCRIS): no se incluyen; si alguna se adopta, va en una solicitud nueva.
- **`org` frente a `persona` jurídica:** si resultan un catálogo aparte, va a `catalog_items`; no requiere tabla nueva.
