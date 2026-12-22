# ADR-030: Nombre SMR y estándar de base de datos SmartSIG v1.0.0 del DBA

- **Estado:** Aceptado (21/12/2026, Luis Roldan). Ajusta ADR-003, ADR-007, ADR-008, ADR-010, ADR-015, ADR-016, ADR-023, ADR-026, ADR-028 y ADR-029. Quedan abiertos los puntos de §5, que no cambian la decisión.
- **Fecha:** 2026-12-21
- **Contexto / Módulo afectado:** todas las APIs (M0 a M11) y `service-template`: `*-infrastructure` (MyBatis, auditoría, outbox), `*-api` (identificadores públicos), `*-bootstrap` (configuración); reglas de `.claude/`; solicitudes al DBA.
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

El repositorio llamaba **PGFC** al sistema que se construye. Ahora mismo se trabaja el **SmartSIG Robustecido (SMR)**. El PGFC es otro proyecto: el portal (PIFC en los documentos del estudio PUCP), que tendrá una estructura parecida y consumirá de SMR.

El DBA (Oswaldo Ríos) entregó el 20/12/2026 el «Manual de instalación y uso – Base de datos SmartSIG v1.0.0» (paquete `smartsig-db_v1.0.0.zip`, carpeta `01_Vigente_BD_v1.0.0` del Drive del proyecto). El manual fija:
- los nombres de los esquemas y de los usuarios por servicio;
- cómo se cambia la base (Flyway en el repositorio del DBA);
- reglas que cada API debe cumplir en cada transacción.

Varias de esas reglas no coincidían con los ADR aceptados:
- esquemas `pgfc_*`;
- columna `version` para el bloqueo optimista;
- auditoría en `outbox_events`;
- roles globales sin entidad (ADR-029);
- esquema `pgfc_integrations` en M10.

El esquema es del DBA (ADR-003), así que el backend se alinea a su estándar.

## 2. Opciones Evaluadas

1. **Adoptar el estándar del DBA y renombrar a SMR (Elegida).**
   - Ventajas: una sola convención entre la base y el código. El estándar ya está entregado como v1.0.0 y `levantar.bat` lo verifica. El nombre del repositorio deja de confundirse con el portal.
   - Desventajas: hay que adaptar el código de `service-template` (§4) y revisar las solicitudes al DBA ya entregadas.
2. **Mantener las convenciones del backend y pedir al DBA que se adapte.** Descartada: el esquema es del DBA (ADR-003) y su v1.0.0 ya está publicada para todo el equipo.

## 3. Decisión Tomada

### 3.1 Nombre y prefijo técnico

- El sistema se llama **SMR** (SmartSIG Robustecido) en la documentación y en los mensajes.
- El prefijo técnico pasa de `pgfc` a `smr` en todo lo que es del backend:
  - paquetes Java `com.smr.<servicio>` y `groupId` `com.smr`;
  - roles `smr-<role>` y scopes `smr-<api>/<resource>:<action>` (ADR-015 y ADR-029); audiencia `smr-<api>`;
  - RabbitMQ: vhost `smr`, exchanges `smr.<api>.events`, `smr.<api>.tasks` y `smr.<api>.audit`, colas `smr.<api>.<purpose>` (ADR-010);
  - tipos de error `urn:smr:problem:...` (ADR-016);
  - propiedades `smr.*` y variables `SMR_*`.
- Los objetos de base de datos usan el prefijo del DBA, `ssg_` (§3.3), no `smr_`.
- No cambian:
  - la carpeta `PGFC/` en disco. **Ajustado el 21/12/2026:** la carpeta pasó a `backend/` al separar el código en un repositorio por servicio (`smr-architecture`, `smr-audit-monitoring`, `smr-platform-security` y uno `smr-<servicio>` por cada módulo nuevo), con `backend-config/` y `backend-fixtures/` al lado. Ver el `README.md` de `smr-architecture`;
  - el contenedor local `pgfc-rabbitmq` y su usuario `pgfc-dev`;
  - las menciones al portal, que sí es el PGFC.

### 3.2 Numeración: `document-management` es M11

La API de documentos (ADR-028) es **M11 `document-management`**, con usuario `svc_m11_documents` y esquema `ssg_documents`. M12 nunca existió.

### 3.3 Base de datos, esquemas y usuarios

Hay una base `prociencia` por ambiente, en una sola instancia de PostgreSQL. Cada servicio tiene su esquema y su usuario, y solo escribe en su esquema.

**Ajustado el 22/12/2026:** la base se llama `prociencia`, no `smartsig`, como la instaló el DBA en AWS desarrollo (Aurora PostgreSQL 17.9, base SmartSIG v1.1.0, con M0 a M10; M11 `ssg_documents` sigue en preparación por el DBA). Ese nombre es el definitivo; los esquemas y los usuarios no cambian.

| Servicio | Usuario | Esquema |
| :-- | :-- | :-- |
| M0 `audit-monitoring` | `svc_m00_audit` | `ssg_audit` |
| M01 `platform-security` | `svc_m01_security` | `ssg_security` |
| M02 `contest-submission-evaluation` | `svc_m02_contest` | `ssg_contest` |
| M03 `project-monitoring` | `svc_m03_projects` | `ssg_projects` |
| M04 `financial-reconciliation` | `svc_m04_reconciliation` | `ssg_reconciliation` |
| M05 `planning-budget` | `svc_m05_planning` | `ssg_planning_budget` |
| M06 `expenditure-execution` | `svc_m06_expenditure` | `ssg_expenditure` |
| M07 `siaf-integration` | `svc_m07_siaf` | `ssg_siaf` |
| M08 `process-orchestration` | `svc_m08_bpm` | `ssg_bpm` |
| M09 `reporting-ai` | `svc_m09_reporting` | `ssg_reporting_ai` |
| M10 `external-integrations` | `svc_m10_external` | `ssg_external` (antes `pgfc_integrations`, ADR-023) |
| M11 `document-management` | `svc_m11_documents` | `ssg_documents` (falta en el manual v1.0.0, §5) |

Otros usuarios:
- `usr_lectura`: consultas y reportes, solo lectura;
- `svc_flyway`: migraciones;
- `svc_etl`: migración de datos desde el SmartSIG actual (ADR-020).

Ninguno lo usa una API.

Contraseñas:
- en local, las del `.env` del paquete del DBA; el backend las lee de `backend-config` (ADR-007);
- en QA y producción están en AWS Secrets Manager y llegan a la API como variables de entorno con los mismos nombres (`${DB_URL:...}`). ADR-007 no cambia.

URL desde el equipo del desarrollador: `jdbc:postgresql://localhost:5432/prociencia?sslmode=require`, con el túnel de AWS Session Manager abierto hacia la base de desarrollo (el puerto local puede cambiarse en `localPortNumber`). Las APIs que corren dentro de AWS no usan el túnel, sino la dirección interna (por coordinar con el DBA). Antes del 22/12/2026 la base corría en Docker con el paquete del DBA (`jdbc:postgresql://localhost:5433/smartsig`, `levantar.bat`).

### 3.4 Cambios de esquema

- Nadie crea tablas a mano.
- Todo cambio es un archivo `V1.x.0__descripcion.sql` en la carpeta del servicio, dentro del repositorio del DBA. Entra por *merge request* y *pipeline*, y lo aplica Flyway con `svc_flyway`.
- La línea base `V1.0.0` no se edita.
- Cada archivo:
  - empieza con `SET LOCAL ROLE ssg_<svc>_owner;`;
  - termina con `SELECT util.pr_apply_standard('ssg_<svc>');` y `RESET ROLE;`.
- La versión instalada está en `util.release`.

El backend sigue sin DDL en su repositorio (ADR-003): no crea `.sql` ni ejecuta Flyway. La propuesta de `/solicitud-dba` se redacta con ese formato, dentro de `solicitudes-dba.md`, y el DBA la lleva a su repositorio.

### 3.5 Contexto de cada transacción

- **Contexto obligatorio:**
  - Toda transacción de una API empieza con `SELECT util.set_context(entidad, usuario, request_id, trace_id, rol)`.
  - Sin contexto no se ve ninguna fila, porque la base filtra por entidad.
  - Lo fija un componente de `*-infrastructure` dentro de la misma transacción, antes de la primera sentencia. Nunca lo fija el dominio ni la aplicación.
- **Origen de cada valor:**
  - `usuario`: el actor de `AuditContext`; en consumidores y tareas programadas, el actor del sistema o del servicio (ADR-026);
  - `request_id`: el `correlationId`;
  - `trace_id`: el de OpenTelemetry;
  - `entidad`: §3.6;
  - `rol`: §5.
- **Motivo de una transición:** si una transición de estado exige motivo, va antes `SELECT set_config('app.justification', ?, true)`, en la misma transacción. El motivo llega del comando y se valida en el dominio.

### 3.6 Entidad (`entity_id`)

- Toda tabla de negocio lleva `entity_id`. La base admite varias entidades, y los datos de prueba traen dos para probar el aislamiento.
- SMR atiende solo a PROCIENCIA, así que cada API toma la entidad de su configuración (`smr.entity-id`, validada con `@Validated`). No la toma del token ni de la petición.
- Los roles siguen siendo globales (ADR-029). La multientidad real llega con el PGFC (el portal) y requiere un ADR nuevo, por ejemplo para llevar la entidad en el token.
- En local la entidad de desarrollo es `00000000-0000-4000-8000-000000000001`.

### 3.7 Identificadores y referencias

- Toda tabla de negocio tiene `id` (interno), `public_id`, `entity_id` y un comentario. Toda columna nueva lleva `COMMENT ON COLUMN`.
- La API, los eventos, las colas y la auditoría exponen solo el `public_id`. El `id` interno nunca sale del servicio.
- Lo de otro servicio se guarda como `<nombre>_public_id`, sin FK ni consultas entre esquemas. Esto confirma la regla de base de datos por servicio.

### 3.8 Bloqueo optimista con `row_version`

- La columna es `row_version`, no `version`.
- El `UPDATE` valida `WHERE id = #{id} AND row_version = #{rowVersion}`. Si `rowsAffected == 0`, el adaptador lanza `ConcurrencyConflictException` y la API responde `409`.
- En el dominio y en el contrato OpenAPI el campo sigue llamándose `version`. El `<resultMap>` lo traduce.

ADR-008 no cambia en lo demás.

### 3.9 Datos personales cifrados por la aplicación

- Los datos personales se guardan cifrados por la aplicación en columnas `*_enc`, junto con un hash para buscarlos (`*_hash`).
- Nunca van en claro: ni en la base, ni en los registros, ni en los eventos.
- El cifrado y el hash van en el adaptador de persistencia (`*-infrastructure`):
  - cifrado autenticado (AES-GCM, con versión de clave, como ADR-019);
  - hash con clave (HMAC), no un hash simple, para que no se pueda adivinar un DNI por fuerza bruta;
  - el dominio trabaja con el valor en claro;
  - las claves van en `backend-config` en local y en AWS Secrets Manager o KMS en QA y producción.
- Aplica sobre todo a `person` de M01 (ADR-017) y a toda copia de datos personales que guarde otra API, como las cuentas congeladas de un pago.

### 3.10 Auditoría por `audit_outbox`

- Lo auditable se registra con un `INSERT` en `audit_outbox` del propio esquema, en la misma transacción que el cambio. Ya no va en `outbox_events`.
- El relay (ADR-011) lo publica en `smr.<api>.audit`.
- Solo M0 escribe en `ssg_audit`.
- Lo demás de ADR-026 no cambia: entradas `DATA_CHANGE` y `WRITE_REQUEST`, cifrado con la clave pública de M0, sin triggers.
- `outbox_events` queda para los eventos y las tareas.

### 3.11 Base local y datos de prueba

- El DBA entrega la base local en Docker (`levantar.bat`, `mantenimiento.bat`) con datos sintéticos (`SSG_LOAD_DEV_DATA=true`) y cuentas de prueba (`admin.demo`, `RT00000002`, `DINA00000001`, etc.). Esos datos nunca van a QA ni a producción.
- El paquete trae ejemplos de funciones de M0 y M01: inicio de sesión, sesiones, activación, roles, menú, búsqueda y auditoría (`docs/procedimientos_ejemplo_m0_m1.md`, `docs/guia_login_y_menus.md`).
- Los menús de la base son de ejemplo: los reales se definen en M01 con el equipo de front.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - una sola convención entre la base y el código;
  - el aislamiento por entidad lo hace la base, así que una consulta sin filtro no expone datos de otra entidad;
  - los datos personales no quedan en claro en la base ni en sus respaldos;
  - el nombre deja de confundir a SMR con el portal.
- **Riesgos / Compensaciones:**
  - Cada transacción hace una llamada más (`util.set_context`). Debe ir en la misma conexión y transacción, y con Virtual Threads no se puede guardar en un `ThreadLocal` fuera de la transacción.
  - Sin contexto la consulta no falla: devuelve vacío. Un `404` o una lista vacía inesperada se revisa primero por el contexto.
  - Los datos cifrados no se pueden ordenar ni buscar por parte del texto. La búsqueda es exacta por `*_hash`; una búsqueda parcial necesita otro diseño.
  - Si se pierden las claves de cifrado, se pierden los datos. Deben tener versión y respaldo.
  - Las solicitudes ya entregadas al DBA (M0, M01, M11) usan nombres y columnas anteriores. Se revisan contra la v1.0.0, que manda.
  - El vhost local `pgfc` debe recrearse como `smr` en el contenedor `pgfc-rabbitmq`.
- **Verificación:**
  - las reglas de `.claude/rules/` se actualizan con este ADR;
  - `service-template` se adapta en un cambio aparte: `row_version`, `util.set_context`, `public_id`, `entity_id`, `audit_outbox` y cifrado de datos personales;
  - pruebas de integración contra la base local del DBA con un usuario `svc_*`.

## 5. Puntos abiertos con el DBA

Revisado el 21/12/2026 contra el paquete `smartsig-db_v1.0.0` (scripts y `docs/`).

**Resuelto por el paquete:**

- `public_id` es `uuid` y lo genera la base (`DEFAULT gen_random_uuid()`); el trigger de control lo hace inmutable (`PF010`) y tampoco deja cambiar `entity_id` (`PF011`). La API lo lee con `RETURNING`.
- `util.set_context(entidad, usuario, request_id, trace_id, rol)`: `usuario` es `app_user.public_id` y `rol` es opcional (solo se copia a `audit_outbox.actor_role`). Existe además `app.client_ip`, que se fija con `set_config` y llena la IP de `audit_outbox` y `user_session`. El paquete trae el patrón `ContextTransactionManager` (`prepareTransactionalConnection`).
- `created_at`, `created_by`, `updated_at`, `updated_by`, `row_version` y `entity_id` los llena un trigger: la API no los envía.
- Cada esquema trae `outbox_events`, `inbox_events`, `idempotency_keys`, `shedlock` (`util.pr_create_technical_tables`) y `audit_outbox` (`util.pr_create_audit_outbox`). `outbox_events` y `audit_outbox` tienen `status` (`PENDING`, `PUBLISHED`, `FAILED`, `DEAD`), `attempts`, `next_attempt_at`, `published_at` y `last_error`, que sirven al relay de ADR-011; el relay solo puede actualizar esas columnas. M0 deduplica por `event_id` (`source_event_id`).
- `user_session` guarda `started_at` y `last_seen_at`, y `account_type` los plazos (`session_idle_minutes`, `session_max_minutes`, editables sin migración): cubre los plazos de ADR-029 con los valores que ya trae: 30 min de inactividad y 480 min (8 h) como máximo (punto 5).

**Diferencias con nuestros ADR, por acordar con el DBA:**

1. **Documentos (ADR-028, decidido; no se negocia):** M11 `document-management` usa el esquema `ssg_documents` y el usuario `svc_m11_documents` (§3.2 y §3.3). En la v1.0.0 `file_type`, `stored_file`, `stored_file_version` y `signature_request` siguen en `ssg_security` (M01) y el paquete deja «Storage» pendiente con el código de auditoría `DOC`. Se le pide al DBA crear `ssg_documents` y `svc_m11_documents`, mover ahí esas tablas y aceptar `M11` como `source_api` en `util.pr_create_audit_outbox` (hoy solo admite `M01` a `M10` y `DOC`).
2. **`audit_outbox` sin cifrar (ADR-026) — resuelto el 21/12/2026 a favor del diseño del DBA:** `changes` (`jsonb`) y `client_ip` (`inet`) van en claro y se quitó el cifrado con la clave pública de M0. Regla nueva en ADR-026 §3.4: la auditoría nunca protege un dato menos que su tabla de origen (campos `*_enc` y datos sensibles como `"changed"`, cuentas bancarias con los últimos 4 dígitos, secretos nunca). No requiere cambios del DBA.
3. **Sesiones en la base (ADR-029) — resuelto el 21/12/2026 a favor del diseño del DBA, con dos límites:** M01 registra los hechos de sesión como `SESSION` en su `audit_outbox` y M0 los guarda en `ssg_audit` (`v_login_log`, ventana de M0), en lugar del logger `AUDIT`. Quedan solo en el logger `AUDIT`: las renovaciones (una por usuario activo cada ~15 min; la última está en `user_session.last_seen_at`) y los intentos con una cuenta que no existe (sin usuario al que asociarse y multiplicables por un ataque; con alarma). Ajustados ADR-029 §3.7, ADR-026 (§3.3, §3.7, §3.8) y el contrato `audit-entry.v1` 1.2.0 de M0 (`SESSION`, solo de M01, obligatorio). **Se pide al DBA:** agregar al `CHECK` `ck_audit_outbox_session` las acciones `MFA_CODE_SENT`, `MFA_CODE_ACCEPTED`, `MFA_CODE_BLOCKED`, `TRUSTED_DEVICE_ADDED` y `TRUSTED_DEVICE_REMOVED` (junto con las tablas del punto 4).
4. **Segundo factor y equipo confiable (ADR-029):** no hay tablas para el código por correo ni para `trusted_devices`; `app_user` aún dice que los OTP los guarda Cognito. **En curso (21/12/2026):** Oswaldo lo está configurando y entregará los scripts. Se esperan las tablas del código y de `trusted_devices`, y las acciones del segundo factor y del equipo confiable en `ck_audit_outbox_session` (punto 3). Hasta recibirlos, M01 no implementa el segundo factor ni los mappers de esas tablas. Al llegar se revisan contra ADR-029 §3.5: código de 6 dígitos guardado solo como HMAC-SHA256 con la clave de M01, 15 min de vigencia y 5 intentos; equipo confiable con SHA-256 del token, navegador y vencimiento a 15 días.
5. **Renovación rotativa (ADR-029) — resuelto el 21/12/2026 con la tabla actual, sin columnas nuevas:** `user_session.public_id` es el `sid`; `session_token_hash` guarda el SHA-256 del secreto del token de renovación vigente (`<sid>.<secreto>`) y se reemplaza en cada renovación (ningún trigger lo impide); `last_seen_at` se actualiza al renovar y `expires_at` = inicio + máximo. Solo M01 consulta la sesión, al renovar; las demás APIs validan el token por JWKS sin consultar la base. Si el hash no coincide con el de la sesión del `sid`, es un reúso y M01 revoca la sesión. Los plazos viven en `account_type` (no en `@ConfigurationProperties`; ADR-029 §3.3 ajustado). **Se pide al DBA:** (a) describir `session_token_hash` como «SHA-256 del token de renovación vigente; cambia en cada renovación»; (b) corregir la guía de login: la consulta «¿sigue abierta?» la hace M01 al renovar, no al validar cada token, y `last_seen_at` se actualiza en cada renovación; (c) agregar `REFRESH_REUSE` al `CHECK` de `end_reason_code`. Los plazos se quedan como los configuró el DBA (`session_idle_minutes` = 30 y `session_max_minutes` = 480; decidido por Luis Roldan el 21/12/2026): no se pide cambiarlos.
6. **Permisos por acción (ADR-029):** RESUELTO el 21/12/2026. El paquete trae `permission`, `role_permission`, `v_user_permission` y `data_scope_code` (`OWN`, `ORG_UNIT`, `ENTITY`). Se confirma ADR-029: SMR no tiene permisos por acción por ahora; la autorización es por rol (claim `roles`) y el menú por rol. M01 no lee ni escribe `permission`, `role_permission` ni `v_user_permission`, y el token no lleva permisos. Se pide al DBA quitarlas de la línea base, o dejarlas vacías y marcadas como no usadas si prefiere conservarlas para otra etapa, y sacar de `guia_login_y_menus.md` la consulta a `v_user_permission`. `data_scope_code` está en `role` y no depende de los permisos; esta decisión no lo cambia.
7. **Postulantes por CTI Vitae:** el tipo de cuenta `APPLICANT` se autentica en CONCYTEC y no puede tener contraseña. RESUELTO el 21/12/2026: CTI Vitae queda fuera del desarrollo inicial. M01 no habilita el ingreso con `auth_method` = `CTI_VITAE` ni crea cuentas `APPLICANT`, y ADR-029 §3.9 queda en espera, sin cambios. Al DBA no se le pide nada: el tipo `APPLICANT` puede quedar en la base sin uso hasta que se retome.
8. **Retención (ADR-014):** RESUELTO el 21/12/2026. Quien purga es la tarea de limpieza de cada API (ADR-014), con plazos en `@ConfigurationProperties`; el comentario de la tabla no manda. Se mantienen 7 días para `PUBLISHED` en `outbox_events` y `audit_outbox` (el `payload` solo lleva `public_id` y códigos, el inbox del consumidor protege contra duplicados y el sondeo se mantiene rápido) y 30 días para `PROCESSED` en `inbox_events`. Se adoptan los estados del DBA: `FAILED` = falló y el relay lo reintenta; `DEAD` = agotó los reintentos, con alarma, y nunca se purga (ADR-011 y ADR-014 ajustados). Se pide al DBA: (a) cambiar el comentario de `outbox_events` a «Purga: PUBLISHED > 7 días» y la línea de `particiones_e_indices.md` que dice 30 días; (b) agregar el índice parcial `(published_at) WHERE status = 'PUBLISHED'` en `outbox_events`, como ya tiene `audit_outbox`; (c) agregar el índice parcial `(processed_at) WHERE status = 'PROCESSED'` en `inbox_events` (ADR-014 §3.3).
9. **Claves AES y HMAC:** RESUELTO para desarrollo el 21/12/2026, solo para M0 y M01. QA y producción se validan cuando se definan esos ambientes, con infraestructura; el paquete del DBA supone el esquema de sobre de KMS para AES y Secrets Manager para HMAC.
   - **M0:** no necesita claves. `ssg_audit` no tiene `*_enc` ni `*_hash` con clave, porque los campos cifrados llegan como `"changed"` (punto 2). Sus sellos (`audit_seals`) son SHA-256 sin clave: detectan cambios, pero su protección real es que la tabla solo admite inserciones y que solo M0 tiene acceso.
   - **M01:** usa una clave AES para `person.document_number_enc`, `birth_date_enc`, `person_contact.value_enc` y `push_device.token_enc`, y una clave HMAC-SHA256 para `person.document_number_hash`, `person_contact.value_hash`, `app_user.login_hash` y el hash del código del segundo factor (ADR-029 §3.5). El HMAC es obligatorio porque `login_hash` de las cuentas con prefijo contiene el documento. Los tokens aleatorios (`user_session`, `account_token`) usan SHA-256 sin clave y las contraseñas, Argon2id.
   - **Desarrollo:** las dos claves van en `backend-config/platform-security.properties` (ADR-007), sin AWS. La clave HMAC es `dev-hmac-key`, la misma de los datos de prueba del DBA, para que funcionen sus usuarios de prueba.
   - **Formato, válido en cualquier ambiente:** el valor cifrado es `versión de clave (1 byte) + nonce (12 bytes) + cifrado + tag`, sin columna de versión. El AAD es tabla, columna y `public_id`, para que un valor no se pueda copiar a otra fila. La clave HMAC no se rota de rutina, porque obliga a recalcular los hashes descifrando.
   - **Normalización antes del HMAC:**
     - usuario: como la guía del DBA, en mayúsculas, sin espacios y sin prefijo;
     - documento: en mayúsculas y sin espacios;
     - correo: en minúsculas y sin espacios;
     - teléfono: solo dígitos.
   - **Al DBA no se le pide nada.**
10. **Ingesta de CloudWatch en M0 (ADR-026):** RESUELTO el 21/12/2026. Lo acordado sigue vigente: CloudWatch queda separado de la auditoría en base de datos. M0 no lee CloudWatch, y por eso no ingiere el acceso de aplicaciones de Cognito, ni pgAudit, ni el logger `AUDIT` de las APIs. Esos registros se consultan en CloudWatch (2 años, alarmas por SNS). A `ssg_audit.audit_entries` solo llega lo que las APIs publican desde su `audit_outbox` por RabbitMQ. El paquete deja preparada esa ingesta:
    - la tabla `audit_ingestion_checkpoints` (`COGNITO`, `PGAUDIT`, `API_FALLBACK`);
    - las fuentes `COGNITO` y `DB` en `source_api` y el tipo `DIRECT_DB_ACCESS`;
    - la columna `source_ref`;
    - las excepciones de los `CHECK` `ck_audit_entries_event` y `ck_audit_entries_ingested`, que admiten filas sin `source_event_id` para esas fuentes y `SESSION` con un `source_ref` de CloudWatch.

    **Ajustado el 21/12/2026 (revisión de la base levantada): esos objetos se dejan como los estableció el DBA, sin uso.** No cambian la decisión, porque solo M0 escribe en `ssg_audit` y M0 no ingiere CloudWatch. Además, desde ADR-029 no queda ninguna sesión que leer de CloudWatch: Cognito solo autentica aplicaciones y las sesiones de usuario llegan de M01 por `audit_outbox`. Quitarlos costaría otra vuelta con el DBA sin cambiar nada en el backend. Reglas para M0:
    - no inserta filas con `source_api` `COGNITO` o `DB`, ni del tipo `DIRECT_DB_ACCESS`, y no llena `source_ref`;
    - no lee ni escribe `audit_ingestion_checkpoints`;
    - guarda siempre `source_event_id`, aunque los `CHECK` no lo exijan para todas las fuentes, porque es lo que evita duplicados al consumir; lo verifica una prueba del adaptador de persistencia de M0.

    **Se pide al DBA solo una cosa:** corregir los comentarios de `audit_entries`, `audit_ingestion_checkpoints` y `source_api`, y el diccionario de tablas. Hoy dicen que el acceso de Cognito y pgAudit llega por CloudWatch, y deben decir que esos objetos quedan reservados y sin uso. Ya no se le pide quitar `audit_ingestion_checkpoints`, las fuentes `COGNITO` y `DB` ni `source_ref`, ni exigir `source_event_id` en todas las filas.
11. **Política de auditoría sin eventos (ADR-026 §3.6) — encontrado el 22/12/2026 en la base v1.1.0 de AWS desarrollo.** El comentario de `ssg_audit.audit_policies` y el documento por módulo del DBA dicen que cada cambio de los opcionales «llega a las APIs por evento». Es el diseño que ADR-026 descartó: M0 no publica eventos, cada API envía todo su catálogo y M0 descarta los opcionales inactivos al consumir. La base ya está bien: consultado el catálogo con `svc_m00_audit`, `ssg_audit` solo tiene `audit_entries`, `audit_policies`, `audit_seals`, `audit_ingestion_checkpoints`, `flyway_schema_history`, `v_login_log` y `v_partition_status`, sin `audit_outbox`, `outbox_events`, `inbox_events`, `idempotency_keys` ni `shedlock`. Sin outbox, M0 no podría publicar ese evento, así que el error está solo en el concepto del texto. **Se pide al DBA:** corregir el comentario de `audit_policies` y el documento por módulo para que digan «M0 descarta los opcionales inactivos al consumir; no se publican eventos de política». No cambia la estructura.
12. **M01 contra la base v1.1.0 (`ssg_security`) — revisado el 22/12/2026 en AWS desarrollo; decidido por Luis Roldan.**
    - **Ya entregado por el DBA:** las tablas de los puntos 3, 4 y 5 están en la base. `login_verification_code` guarda un código por usuario como HMAC, con intentos y bloqueo. `trusted_device` guarda el SHA-256 y el vencimiento. El `CHECK` de `audit_outbox` admite las acciones de sesión del glosario y `end_reason_code` admite `REFRESH_REUSE`. Falta revisar la descripción de `session_token_hash` (punto 5 a).
    - **Nombres: se adoptan los de la base.** El nombre de cada objeto lo decide el DBA (Oswaldo); el backend solo propone. Por eso los nombres son `app_user`, `role`, `user_role`, `menu_item`, `role_menu_item`, `user_session`, `trusted_device`, `org_unit`, `catalog`, `catalog_item`, `notification_template`, `notification` y `exchange_rate`. El glosario de M01 los usa. Los nombres del dominio no cambian (`User`, `MenuItem`, `OrganizationalUnit`, `MessageTemplate`): se traducen en los `<resultMap>`. `Institution` no tiene tabla propia: es `person` con `person_type = 'J'`.
    - **Varios usuarios por persona.** Una persona puede tener una cuenta por tipo (`account_type`: `STAFF`, `PROJECT_LEAD`, `APPLICANT`, `EXTERNAL`). El `sub` del token es el `public_id` de `app_user`, así que una misma persona puede tener más de un `sub`. El ingreso busca por tipo, prefijo y `login_hash`. Los estados son los de la base: `PENDING_ACTIVATION`, `ACTIVE`, `LOCKED` y `DISABLED`. ADR-029 §3.2 está ajustado.
    - **Una sola aplicación:** `application` tiene una sola fila, SMR. `menu_item` y `user_session` apuntan a ella, y el diseño de ADR-029 no cambia.
    - **Contraseñas:** el `CHECK` de `user_credential` solo admite `$argon2id$…` o bcrypt, sin el prefijo `{id}` de `DelegatingPasswordEncoder`. M01 guarda el hash sin prefijo. La opción a) de ADR-029 §3.6 (`{legacy}`) no cabe en la base, así que las cuentas migradas nacen `PENDING_ACTIVATION` y se activan con `account_token` (opción b).
    - **Bloqueo de cuenta:** se adopta el bloqueo fijo del DBA (`max_failed_attempts` = 5 y `lockout_minutes` = 15 en `account_type`); ADR-029 §3.8 está ajustado. Al DBA no se le pide nada.
    - **Cuerpo de las plantillas en S3 (pendiente con infraestructura y el DBA):** `notification_template.body_s3_key` deja el texto en S3, así que M01 necesita leer S3. Entra en la primera versión, porque el código del segundo factor y la activación de cuentas se envían por correo. Propuesta: M01 lo lee desde el inicio por un puerto (`TemplateBodyStore`) con un adaptador de S3; en desarrollo, un adaptador que lee archivos del classpath; el cuerpo se guarda en caché en Redis (ADR-004). Hay que confirmar el bucket y el prefijo, el permiso de lectura de M01 (IRSA en EKS), si el bucket tiene versionado (cambiar el texto no queda en la auditoría de la base) y qué servicio envía los correos (¿SES?).
    - **Alcance de la primera versión:** menú, roles, usuarios y datos básicos de la persona. El resto se completa en el camino y se revisa contra la base cuando toque:
      - datos bancarios: no hay tabla en `ssg_security` y el DBA puso `payment_account` en M06, pero el glosario dice que solo M01 los escribe;
      - cuentas `STAFF` sin persona (`ck_app_user_person`), cuando ADR-029 dice que el usuario siempre es una persona;
      - `role.data_scope_code`, `user_role.org_unit_id` y la vigencia `valid_from`/`valid_to`;
      - notificaciones: `announcement` y `push_device`;
      - `user_delegation`, `staff_member`, `person_verification` y `exchange_rate`;
      - los tipos `DATA_ACCESS`, `DATA_EXPORT`, `ACCESS_DENIED` y `PROCESSING_FAILURE` de `audit_outbox`, que ADR-026 manda a CloudWatch y M01 no usa.
    - **La solicitud de M01 del 17/12/2026** (`smr-platform-security/docs/persistencia/solicitudes-dba.md`) queda reemplazada por la base v1.1.0.
13. **Auditoría contra la base v1.1.0 (`ssg_audit` y `audit_outbox`) — revisada el 22/12/2026 en AWS desarrollo; decidido por Luis Roldan.**
    - **Coincide con ADR-026:** solo `ssg_audit_rw` (rol de `svc_m00_audit`) toca `ssg_audit`, sin `DELETE`; un trigger impide cambiar o borrar `audit_entries` y `audit_seals`; la clave única `(source_event_id, occurred_at)` evita duplicados; `fn_search_entries` exige rango de fechas; sellos SHA-256 encadenados; `v_login_log` y el `CHECK` de sesión completos.
    - **Formato del mensaje: se adopta el del DBA.** El mensaje `audit-entry.v1` (contrato 2.0.0 en `smr-audit-monitoring`) es la fila de `audit_outbox` en JSON con los nombres de sus columnas; el relay no envía las columnas de control y M0 la inserta con `ssg_audit.pr_register_entry`. El tipo de actor, `operation_id`, `client_id` y `on_behalf_of` van en `details`, y en `SESSION` las claves que lee `v_login_log` (`session`, `application`, `user_agent`, `attempts`, `reason`). ADR-026 §3.4 y §3.5.3 ajustados.
    - **Agregados sin clasificar: se guardan.** Sin `auditClass` en el mensaje, M0 decide con `audit_policies`: un agregado que no está registrado se guarda y se registra como opcional activo, «sin clasificar» hasta que la UTI lo revise (`updated_at` vacío). Los obligatorios los carga M0 desde su configuración. ADR-026 §3.6 ajustado.
    - **Particiones y sellos:** mensuales; M0 ejecuta `fn_seal` cada 5 min y `pr_run_daily_maintenance` cada día, procedimientos `SECURITY DEFINER` del DBA (M0 sigue sin DDL). Sin ShedLock: `fn_seal` usa `pg_advisory_xact_lock`.
    - **Se pide al DBA (solo textos):** (a) el comentario de `audit_outbox.changes` dice que se enmascara «según `ssg_audit.audit_policies.protected_fields`», pero ninguna API puede leer `ssg_audit`: debe decir que cada API define en su código los campos que enmascara y que `protected_fields` es solo referencia en M0; (b) el comentario de `fn_seal` dice que M0 la ejecuta «con ShedLock», pero `ssg_audit` no tiene `shedlock` ni lo necesita: debe decir que se puede ejecutar en paralelo porque se serializa con `pg_advisory_xact_lock`.
    - **`service-template` adaptado el 22/12/2026:** arma la fila de `audit_outbox` (`AuditOutboxRowFactory`) sin cifrar, con la ruta con plantilla y `source_api` de `smr.audit.source-api`, y el relay publica la fila en JSON sin sus columnas de control, con los estados `FAILED` y `DEAD`. Las columnas `*_hash` solo van si el módulo las declara (`hash-fields`). Falta que la base local de la plantilla tenga `audit_outbox`, y el resto del estándar (ver abajo).

Revisar también contra la v1.0.0 las solicitudes ya entregadas de M0, M01 y M11.
