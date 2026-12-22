# ADR-026: Auditoría en M0 (`audit-monitoring`): esquema único `ssg_audit` alimentado por cola

- **Estado:** Aceptado (16/12/2026: acordado en la reunión de coordinación de la tarde y aprobado por Óscar; reemplaza en parte a ADR-024, ajusta ADR-023 §3.5 y registra excepciones acotadas a ADR-010, ADR-011 y ADR-013). Ajustado el 21/12/2026 (ADR-030 §5): el mensaje ya no se cifra con la clave pública de M0 y los valores protegidos se enmascaran en origen (§3.4). Incluye los ajustes de la revisión de factibilidad del backend del mismo día (§1.3)
- **Ajustado por ADR-029 (aceptado el 21/12/2026):** las sesiones de usuario (inicios, fallos, código, bloqueos, renovación, cierre, cambios de contraseña) las registra M01, no Cognito (ADR-029 §3.7). Ajusta §1, §3.7 y §3.9; Cognito solo registra los accesos de las aplicaciones.
- **Ajustado el 21/12/2026 (ADR-030 §5, punto 3):** se adopta el diseño del DBA: los hechos de sesión de M01 son un tercer tipo de entrada, `SESSION`, en `audit_entries` (por `audit_outbox` y cola, como los demás; obligatorio; consulta en `v_login_log` y en la ventana de M0). Solo quedan en el logger `AUDIT` las renovaciones y los intentos con cuentas inexistentes. Ajusta §3.3, §3.7 y §3.8.
- **Ajustado el 21/12/2026 (ADR-029 §3.7):** los campos técnicos que cambia el ingreso no generan `DATA_CHANGE`, porque ya quedan como `SESSION` (§3.5.1).
- **Ajustado el 22/12/2026 (base v1.1.0, ADR-030 §5 punto 13):** el mensaje `audit-entry.v1` (2.0.0) es la fila de `audit_outbox` en JSON, con los nombres de sus columnas, y M0 la inserta con `ssg_audit.pr_register_entry` (§3.4, §3.5.3). El mensaje ya no dice si el agregado es obligatorio: M0 lo decide con `audit_policies`, y guarda los agregados que no están registrados como «sin clasificar» (§3.6). Las particiones son mensuales; M0 dispara su creación y el sellado con los procedimientos del DBA (§3.2, §3.3).
- **Ajustado el 22/12/2026 (regla opt-out, decidido por Luis Roldan):** cada API audita **por defecto todos sus agregados de negocio** que escribe, y no solo los que su equipo decida declarar. Así la UTI controla desde M0 qué se guarda, también al auditar algo nuevo (por ejemplo, los comprobantes por hito o el avance técnico por meta de M03), sin pedir un cambio en la API. Solo se excluye un adaptador con `@AuditExempt` y una causa cerrada (copia sincronizada, modelo de lectura o datos técnicos), y ArchUnit lo verifica. La carga medida en la auditoría por triggers de SmartSIG es baja (§3.6). Ajusta §3.5.1, §3.6 y §4.
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:**
  - nuevo módulo **M0 `audit-monitoring`**: único dueño del esquema `ssg_audit` y de sus credenciales. Recibe la auditoría por cola, administra lo auditado y expone la ventana de monitoreo;
  - todas las APIs de SMR (M01 a M11; M11 es `document-management`, ADR-028):
    - `*-domain`: puerto `AuditTrail`; los puertos de repositorio de los agregados auditados reciben el estado anterior y el nuevo;
    - `*-application`: contexto de auditoría `AuditContext` (`ScopedValue` de Java 25) con el actor, la IP y la ruta;
    - `*-infrastructure`: adaptador que guarda la entrada de auditoría, con los valores protegidos ya enmascarados, en el outbox de la propia API, dentro de la transacción del cambio; los consumidores de mensajes y las tareas programadas fijan el actor del contexto;
    - `*-api`: filtro que llena el contexto, registra las escrituras que fallan y envía al logger `AUDIT` los accesos y las escrituras exitosas;
    - `*-bootstrap`: exchange `smr.<api>.audit`, bulkhead del filtro y configuración de lo auditado (la clave pública de M0 se quitó el 21/12/2026, §3.4).
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

ADR-024 dejó los cambios de datos en una tabla `audit_records` **en el esquema de cada API**, los accesos en CloudWatch y una consulta consolidada en M09 que junta todo por REST y por CloudWatch. Después de aceptarlo:

- **El equipo pidió una sola fuente**, como el esquema `bytsscom_auditoria` de SmartSIG: no tener la auditoría repartida en cada esquema, y tomarla de un solo lugar para su análisis y para una ventana de monitoreo.
- **Infraestructura confirmó (16/12/2026)** que todos los esquemas de SMR van en **la misma instancia de PostgreSQL**, e informó que **Lambda no estará en la plataforma**.
- **En la reunión de coordinación del 16/12/2026 por la mañana** el equipo pidió:
  - que la auditoría tenga un **servicio propio**, no M09 (Juan y Fernando);
  - como mínimo, lo que muestra la pantalla de SmartSIG: tabla, id, columna, valor anterior y nuevo, evento, usuario, IP, fecha y ruta; y poder **«matricular» y «quitar»** lo auditado (Betto);
  - registrar también las **operaciones y eventos que fallan, con alertas por correo** (Fernando).
- **La reunión de coordinación del 16/12/2026 por la tarde** (Óscar Camacho, Oswaldo Ríos como DBA, Juan, Fernando, Betto y Luis) revisó la primera versión de este ADR, en la que cada API insertaba directo en `ssg_audit`, y acordó:
  - **un solo servicio dueño del esquema y de sus credenciales**: ninguna otra API accede a `ssg_audit`, ni siquiera solo para insertar (Oswaldo);
  - la auditoría llega a ese servicio **de forma asíncrona por cola**, para absorber los picos y no perder registros si el servicio o la base no están disponibles (Oswaldo y Juan; lo cerró Óscar). Los datos sensibles viajan ofuscados;
  - **sin triggers**: la auditoría se arma en la capa de infraestructura del backend, lo que además libera a la base de esa lógica (Óscar);
  - **separar los logs de la auditoría** (Fernando): los logs técnicos, los errores del sistema, las sesiones de Cognito y los accesos directos a la base quedan en CloudWatch y en Cognito. En la base de auditoría va lo que el usuario escribe, no las lecturas (Oswaldo);
  - la auditoría la consulta **solo la UTI**;
  - las **particiones** las propone el DBA con la data histórica, probablemente por año o periodo y no por mes;
  - el servicio es **M0** y la API de documentos, **M11** (ADR-028).

Restricciones que se mantienen:

- El backend no ejecuta DDL ni crea triggers (ADR-003). El esquema, la tabla, las particiones y los permisos los crea el DBA.
- Base de datos por servicio (`patrones-distribuidos-datos.md` §1): con esta decisión se cumple, porque solo M0 toca `ssg_audit`.
- Se publica solo desde el outbox, con publisher confirms (ADR-010 y ADR-011).
- Los eventos de integración no llevan datos personales (ADR-013). El mensaje de auditoría los necesita, así que esta decisión registra una excepción acotada (§3.4).
- SMR nunca ve las credenciales; las sesiones las registra Cognito (ADR-015). *Ajustado por ADR-029: M01 guarda las credenciales y registra las sesiones (como `SESSION` en esta tabla desde el ajuste por ADR-030 §5).*
- Los requisitos del D.S. 016-2024-JUS, art. 46.3, siguen como en ADR-024 §1.3: sesiones, visualización, modificación, eliminación, importación y exportación de datos personales, al menos 2 años consultables y disponibles de inmediato.

### 1.1 Cómo funciona hoy la auditoría de SmartSIG

Verificado el 16/12/2026 en el código de `main` (`core` y `core.api`) y en la base local, que es una copia de producción. SmartSIG tiene **dos mecanismos independientes**, más el historial de servicios externos.

**Mecanismo 1: tablas matriculadas** (esquema `bytsscom_auditoria`, pantalla «Seguridad › Auditoría»). Es el que el equipo conoce y muestra.

| Pieza | Qué hace |
| :-- | :-- |
| `AuditFilter` (librería `core`, en todas las APIs) | En cada petición que no es `GET` con usuario autenticado, llama a `transaction_begin()` y confirma (`commit`) antes de ejecutar la operación. Al terminar, guarda `end_ticks` y el método. La captura del cuerpo está comentada en el código: `body_data` está vacío en las 196 transacciones de la base local |
| `transaction_begin()` | Inserta en `aud_transaction` el usuario, `id_userauth`, `id_persona`, la IP (de `X-Forwarded-For`), el servicio y la ruta (`command`). Guarda el id en `SET_CONFIG('varsession.idtransaction', id, false)`: una variable **de la sesión de la conexión, no de la transacción** |
| Pantalla «matricular tabla» (`POST /api/core/audit`, sin `@PreAuthorize`) | `AuditoriaService` arma como texto una función `sysfn_<ms>` y un trigger `systg_<ms>` por tabla y los ejecuta con `@Update("${text}")`: **DDL desde la aplicación**. «Quitar tabla» los borra igual |
| Función `sysfn_*` (trigger `BEFORE` por fila) | Lee el id de la variable de sesión con `get_current_transaction()`. Inserta una fila por tabla tocada en `aud_table` (tabla, operación, clave primaria) y una fila por columna cambiada en `aud_data` (valor anterior y nuevo) |
| Pantalla de consulta | Lista las transacciones (fecha, IP, usuario, ruta, método) y, al abrir una, las tablas tocadas con sus columnas, valor anterior y nuevo |

Estado en la base:
- **37 tablas matriculadas en producción** (`aud_register`, compartido por el usuario el 16/12/2026): 33 de `bytsscom_bytsig` y 4 de `bytsscom_bytcore`, matriculadas una a una entre el 02/04/2025 y el 10/11/2026. Agrupadas por el módulo de SMR que las reemplaza:

  | Módulo SMR | Tablas matriculadas en SmartSIG |
  | :-- | :-- |
  | M01 (`access`, `person`) | `bytcore.persona`, `bytcore.user_auth`, `bytcore.user_role`, `bytsig.usuario` |
  | Documentos (ADR-028) | `bytcore.file_version` |
  | M02 convocatoria y postulación | `convocatoria`, `postulante`, `postulante_form_data` |
  | M02 evaluación | `postulante_evaluador`, `postulante_eval_evaluador`, `postulante_eval_observaciones`, `postulante_formato_eval`, `retroalimentacion`, `retroalimentacion_detalle` |
  | M02 selección e ILO | `panel_seleccion_panelista`, `panel_seleccion_propuesta`, `panel_seleccion_propuesta_ilo` |
  | M02 encuestas | `encuesta_respuesta`, `encuesta_respuesta_opcion` |
  | M03 contrato y proyecto | `contrato`, `proyecto`, `proyecto_estado`, `proyecto_ppto`, `proyecto_componente_ind`, `carta_fianza` |
  | M03 informes y logros | `proyecto_informe`, `proyecto_informe_ind_logro`, `producto_academico`, `proyecto_supervision` |
  | M03 gasto y devoluciones | `proyecto_comprobante`, `proyecto_comprobante_det`, `proyecto_dev` |
  | M03 plan de adquisiciones (PAC) | `pac`, `pac_item`, `pac_conforme`, `pac_fecha`, `pac_item_fecha` |

  Es el punto de partida de la lista de agregados obligatorios por módulo (§3.6 y ADR-024 §3.7): lo que PROCIENCIA ya decidió auditar.
- **En la copia local se vació `aud_register`** para que no registre más auditoría, y quedan 34 triggers `systg_*` activos: faltan `encuesta_respuesta`, `pac_fecha` y `pac_item_fecha`. Por eso la copia local no sirve para medir la matrícula; la fuente es producción.
- Los ids de transacción ya superan los 36 millones; la copia local solo conserva desde el 27/11/2026 (196 transacciones, 208 tablas y 355 columnas).

Fallas encontradas:
- **El cambio puede quedar a nombre de otro usuario.** El filtro guarda el id en una conexión del pool y la confirma. La operación de negocio puede tomar otra conexión, cuya variable de sesión conserva el id de una petición anterior, quizá de otro usuario. Lo mismo pasa con los `GET` que escriben, porque el filtro no abre transacción para ellos. Es un riesgo del diseño visto en el código; la copia local no tiene concurrencia para demostrarlo.
- **Cambios sin usuario:** si la conexión no tiene la variable, `get_current_transaction()` crea una transacción con el rol de la base y la IP de la conexión. En la copia local hay 20 transacciones así (`bytsscom_auditoria`, IP del servidor), con 31 cambios en `user_auth` y otros en `proyecto` y `convocatoria`.
- **Ruido:** un `UPDATE` sin cambios igual crea una fila en `aud_table` sin operación (19 de 38 filas de `proyecto`, por ejemplo con `/arap/refresh`).
- **No registra** lecturas, exportaciones, inicios ni cierres de sesión, intentos fallidos, `401` ni `403`, ni las peticiones que fallan antes de tocar una tabla.

**Mecanismo 2: trigger genérico en 572 tablas** (`public.change_trigger()` → `public.tbl_audit_iud`).

- Triggers `BEFORE` por fila en 572 tablas: 376 de `bytsscom_bytsig`, 103 de `bytsscom_bytcore`, 66 de `bytsscom_bytpoa` y 27 de `bytsscom_bytsiaf`, incluidas las tablas internas del BPM (`act_*`).
- Guarda la fila completa antes y después en JSON (`old_val`, `new_val`). En `who` queda el rol de la base (`bytsscom_bytsig`, `bytsscom_bytsiaf`, `postgres`), y en `remote_address`, la IP del servidor de aplicaciones, no la del usuario.
- **35 GB y 33,8 millones de filas,** con un solo índice (la clave primaria): cualquier búsqueda por fecha, tabla o registro recorre la tabla completa.
- **Ningún código ni pantalla la lee.** La vista `vw_tabla_auditoria` (filtra `contrato`, `persona`, `convocatoria` y `proyecto_equipo`) tampoco se usa. Solo se consulta directo en la base.
- En una muestra del 0,05 %, una de cada cuatro filas es de `proyecto_actividad_periodo`; le siguen `proyecto_comprobante`, `proyecto_ppto`, `certificado_clasif` y `certificado_secuencia`, en su mayoría altas y bajas por borrar y reinsertar.

**Historial de servicios externos** (`historico_consultas_servicio`): un `INSERT` directo por cada consulta a SUNAT, RENIEC, CTI Vitae y CV-DINA, con su pantalla. No incluye SIAF ni Turnitin. Lo reemplaza ADR-023.

### 1.2 Comparación con esta propuesta

| Aspecto | SmartSIG (mecanismo 1) | SmartSIG (mecanismo 2) | SMR (esta propuesta) |
| :-- | :-- | :-- | :-- |
| Dónde | Esquema `bytsscom_auditoria`, 3 tablas | `public.tbl_audit_iud` | Esquema `ssg_audit` de M0, una tabla `audit_entries` |
| Qué se audita | 37 tablas matriculadas (producción) | 572 tablas | Agregados declarados (ADR-024 §3.7), los opcionales activables desde M0, y las escrituras que fallan |
| Cómo se agrega o se quita | DDL desde la pantalla | DDL manual | Código del adaptador y configuración; sin DDL desde la aplicación |
| Quién escribe en la base | Trigger por tabla | Trigger genérico | Solo M0, al consumir la cola. Cada API arma la entrada en su adaptador (cambios) y en su filtro (peticiones) |
| Misma transacción que el cambio | Los datos sí; la cabecera se confirma antes | Sí | La entrada se guarda en el outbox de la API en la misma transacción que el cambio; llega a `ssg_audit` segundos después |
| Usuario | Del token, pero puede quedar el de otra petición o el rol de la base | Rol de la base | `sub` del token, `client_id` y `on_behalf_of`, tomados del contexto de la petición (`ScopedValue`, §3.5.1) |
| IP y ruta | Sí (cabecera de la transacción) | IP del servidor | Sí, en cada entrada |
| Valor anterior y nuevo | Por columna, todas las columnas que cambian | Fila completa | Solo los campos cambiados; secretos nunca y sensibles enmascarados |
| Acción de negocio (enviar, aprobar) | No: solo `I`, `U`, `D` | No | Sí (`action`) |
| Escrituras que fallan | No | No | Sí (`WRITE_REQUEST` con su resultado); las exitosas, en CloudWatch (logger `AUDIT`) |
| Lecturas y exportaciones de datos personales | No | No | Sí, en CloudWatch (logger `AUDIT`) |
| Sesiones e intentos fallidos | No | No | Sí: `SESSION` en `ssg_audit` (ajuste por ADR-030 §5); renovaciones e intentos con cuentas inexistentes en CloudWatch |
| `401` y `403` | No | No | Sí, en CloudWatch (logger `AUDIT`) |
| Cambios hechos directo en la base | Sí, sin usuario | Sí, con el rol | Con pgAudit en CloudWatch, si se activa |
| Consulta | Pantalla por transacción | Ninguna | Ventana de M0 (cambios y escrituras fallidas) y CloudWatch (lo demás), unidos por `correlationId` |
| Volumen y mantenimiento | Ids sobre 36 millones; sin particiones | 35 GB, un índice, sin particiones | Particiones (granularidad del DBA), índices por consulta y archivo |
| Permisos | La aplicación puede leer y borrar | La aplicación puede leer y borrar | Solo M0 lee e inserta; las demás APIs no tienen acceso al esquema |

Lo que SMR conserva del mecanismo 1: un esquema propio, la cabecera con usuario, IP y ruta, el valor anterior y nuevo por campo, el agregar o quitar lo auditado y una pantalla de consulta. Juan y Fernando lo pidieron así: no quitarle funcionalidad a SmartSIG, sino fortalecerla.

### 1.3 Revisión de factibilidad del backend (16/12/2026)

Al revisar cómo implementar lo acordado sobre `service-template` y la copia de producción de SmartSIG, el equipo backend encontró cuatro puntos que esta versión ya incorpora:

| # | Hallazgo | Ajuste |
| :-- | :-- | :-- |
| 1 | El adaptador de persistencia no tiene el estado anterior dentro de la transacción del cambio: en la plantilla, el servicio lee en una transacción y actualiza en otra, y el `UPDATE` solo envía el estado nuevo | El servicio pasa al puerto del repositorio el estado anterior que ya cargó y el nuevo. El bloqueo optimista garantiza que, si la escritura tiene éxito, ese estado anterior es el que había en la base (§3.5.1) |
| 2 | El actor, la IP y la ruta se conocen en `*-api`, pero la entrada se arma en `*-infrastructure`; pasarlos por cada comando y cada puerto ensucia el dominio | Un `ScopedValue` de Java 25 (`AuditContext`) definido en `*-application`, que llena el filtro y que fijan los consumidores de mensajes y las tareas programadas (§3.5.1) |
| 3 | Registrar en el outbox **cada** escritura duplica las filas de los cambios auditados y se dispara con el autoguardado de los formularios en los cierres de convocatoria | `WRITE_REQUEST` solo para las escrituras que fallan; las exitosas siguen en el logger `AUDIT` como en ADR-024 §3.3, y su cambio queda como `DATA_CHANGE` con la IP y la ruta (§3.5.2) |
| 4 | Llevar la política de lo auditado a cada API exige un evento, un consumidor con inbox en cada API y una llamada REST al arrancar, con el riesgo de que una API quede con una política vieja | Cada API envía siempre los agregados de su catálogo y **M0 filtra** los opcionales inactivos al consumir. M0 no publica eventos y no necesita outbox ni inbox (§3.6) |

Volumen de referencia, medido en la copia de producción de `tbl_audit_iud` (muestra del 1 %): entre 0,6 y 1,7 millones de filas al mes en las 37 tablas matriculadas, con un pico de cerca de 1 millón en un día (12/12/2025). Con una entrada por cambio de agregado, que agrupa varias filas, la cota superior es de unos 12 millones de entradas al año: las particiones por año son razonables.

## 2. Opciones Evaluadas

1. **Opción A: escritura directa en `ssg_audit`**, con permiso solo de `INSERT` para cada API. Era la elegida en la primera versión de este ADR.
   - A favor: es transaccional y no suma broker.
   - En contra:
     - cada API necesita credenciales sobre un esquema ajeno; la reunión acordó que solo el dueño tenga acceso (Oswaldo);
     - si `ssg_audit` falla, fallan las escrituras de todas las APIs;
     - la tabla pasa a ser un contrato compartido por todas las APIs;
     - los picos de todas las APIs caen directo sobre la misma tabla.
2. **Opción B (Elegida): outbox de cada API → cola → M0**, que es el único que inserta en `ssg_audit`.
   - A favor:
     - un solo dueño del esquema y de sus credenciales; se cumple la base de datos por servicio;
     - la entrada se guarda en el outbox **en la misma transacción que el cambio**: si el cambio se confirma, su auditoría no se pierde aunque M0 o su base no estén disponibles; espera en la cola;
     - la cola absorbe los picos (cierres de convocatoria);
     - el contrato compartido es un mensaje versionado, no una tabla.
   - En contra:
     - segundos de retraso hasta que la entrada se ve en la ventana;
     - datos personales en el mensaje: nunca menos protegidos que en su tabla de origen (§3.4) y se registra una excepción a ADR-013;
     - un exchange más por API en la topología de ADR-010;
     - más filas en el outbox de cada API.
3. **Opción C: todo en CloudWatch**, incluidos los cambios escritos después del commit.
   - En contra: no es transaccional (un cambio puede quedar sin auditar), los valores de los cambios con datos personales quedan fuera de la base y las consultas de auditoría a 2 años son más difíciles que en SQL. Es la opción B de ADR-024, ya descartada.
4. **Opción D: mantener ADR-024** (`audit_records` por API) y que M09 copie todo a su esquema.
   - En contra: la auditoría queda dos veces (en cada API y en M09), y es justo lo que el equipo pidió evitar. Óscar señaló además que, sin saber dónde ocurrió un suceso, habría que buscar en todos los esquemas.
5. **Opción E: servicio de auditoría al que cada API llama por HTTP** en cada cambio.
   - En contra: si M0 se cae o se pone lento, cada escritura de negocio falla, espera o pierde su registro, y el cambio y su registro dejan de estar en la misma transacción.
6. **Opción F: triggers, como SmartSIG.**
   - En contra: M0 necesitaría permisos para crear triggers en los esquemas de todas las APIs (DDL desde la aplicación, prohibido por ADR-003); la lógica de comparar y grabar recarga la base en cada escritura (Óscar); y el trigger no conoce el usuario real (§1.1).

## 3. Decisión Tomada

### 3.1 M0 `audit-monitoring`

| Elemento | Valor |
| :-- | :-- |
| Módulo | **M0** |
| Nombre técnico (`<api>`) | `audit-monitoring` |
| Esquema (propuesta al DBA) | `ssg_audit` |
| Cola de entrada | `smr.audit-monitoring.audit-entries` (quorum), con `.retry` y `.dlq` (ADR-010) |
| Exchange de eventos | Ninguno: M0 no publica eventos y no tiene `outbox_events` ni `inbox_events` (§3.6) |
| Scopes | `smr-audit-monitoring/<resource>:<action>` (ADR-015) |
| Problemas de negocio | `urn:smr:problem:audit-monitoring:<code>` (ADR-016) |
| Gateway | `/audit-monitoring/v1/...`, solo la ventana de monitoreo y la política de lo auditado (ADR-022) |

- **Responsabilidades:**
  - consumir la cola de auditoría e insertar en `audit_entries`;
  - administrar lo auditado (§3.6);
  - exponer la ventana de monitoreo (§3.8), incluido el consumo de servicios externos.
- **Lo que no hace:** no lee CloudWatch, Cognito ni pgAudit (§3.7), ni ninguna API lo llama para registrar.
- **Por qué no M09:** M09 es de reportes e IA y no debe poder leer la auditoría, que concentra datos personales. Un servicio pequeño y dedicado deja el acceso en un solo lugar fácil de revisar, y separa la auditoría de lo que audita (M01 también se audita a sí mismo, por ejemplo los cambios de roles).

### 3.2 Tabla `audit_entries`

- **Tipos de entrada (`AuditEntryType`):**

  | `entry_type` | Qué registra | Quién arma la entrada |
  | :-- | :-- | :-- |
  | `DATA_CHANGE` | Cambio de un agregado auditado: solo los campos cambiados, con la acción de negocio | Adaptador de persistencia de la API, en la transacción del cambio (§3.5.1) |
  | `WRITE_REQUEST` | Petición de escritura (`POST`, `PUT`, `PATCH`, `DELETE`) **que falló**: `4xx` salvo `401` y `403`, y `5xx` | Filtro de `*-api` (§3.5.2) |
  | `SESSION` | Hecho de sesión de un usuario: inicio correcto y fallido sobre una cuenta que existe, código del segundo factor, bloqueo, activación, cierre, equipo confiable y contraseña (ADR-029 §3.7; ajuste por ADR-030 §5). Obligatorio | Solo M01, en su `audit_outbox`; los fallos en una transacción propia |

  Las escrituras exitosas (su cambio ya queda como `DATA_CHANGE`), las lecturas, exportaciones, `401`/`403`, renovaciones de sesión e intentos con cuentas inexistentes, accesos directos a la base y fallas de procesamiento **no van a esta tabla**: quedan en CloudWatch y en Cognito (§3.7).

- **Columnas (propuesta al DBA):**

  > **Ajustado el 22/12/2026:** manda la tabla que construyó el DBA (base v1.1.0), con sus nombres: `id`, `source_event_id` (el `event_id` del mensaje), `source_api` (`M01`…), `actor`, `actor_role`, `db_user`, `client_ip`, `route` (con plantilla), `result_code` (`OK`, `FAILED`, `DENIED`, `ERROR`), `aggregate_public_id`, `business_action`, `version_from`, `version_to`, `changes`, `details`, `correlation_id`, `trace_id`, `entity_id` y `received_at`. El tipo de actor, `operation_id`, `client_id` y `on_behalf_of` van en `details`. La tabla siguiente queda como la propuesta original.

  | Columna | Contenido |
  | :-- | :-- |
  | `audit_entry_id` | UUID v7 generado por la API que arma la entrada; también es el id del mensaje |
  | `entry_type` | Tipo de la tabla anterior |
  | `occurred_at`, `recorded_at` | Cuándo ocurrió (en la API) y cuándo lo guardó M0 (UTC) |
  | `api`, `operation_id` | API y `operationId` del contrato, o el evento o tarea que originó el cambio |
  | `actor_type`, `actor_id`, `client_id`, `on_behalf_of` | `USER`, `SERVICE` o `SYSTEM`; `sub` o `client_id`; persona por la que actúa un servicio (M08, ADR-021) |
  | `source_ip`, `request_path`, `http_method` | IP de origen (de `X-Forwarded-For` del gateway), ruta sin parámetros de consulta y método. Se llenan en los dos tipos cuando nacen de una petición, como la cabecera de SmartSIG |
  | `outcome`, `http_status`, `duration_ms` | Resultado (`SUCCESS`, `DENIED`, `NOT_FOUND`, `INVALID`, `CONFLICT`, `ERROR`) |
  | `aggregate_type`, `aggregate_id`, `aggregate_version`, `action` | Agregado tocado y acción de negocio (`CREATE`, `UPDATE`, `DELETE`, `SUBMIT`, `APPROVE`, `REASSIGN`) |
  | `changes` | Solo en `DATA_CHANGE`: `[{ "field", "old", "new" }]` con los valores protegidos de §3.4 |
  | `details` | JSON con lo propio de cada tipo (ej. código de problema de un `422`), sin datos personales |
  | `correlation_id` | `X-Correlation-Id`; une las entradas de una operación con sus logs en CloudWatch |

- **Particiones e índices (DBA):**

  > **Ajustado el 22/12/2026:** el DBA las hizo **mensuales** (creadas hasta diciembre de 2027) con la clave única `(source_event_id, occurred_at)`, índices por actor, agregado, tipo, entidad, IP y `correlation_id`, y sellos SHA-256 encadenados (`audit_seals`, `fn_seal`, `fn_verify_seals`). Un trigger impide `UPDATE` y `DELETE` en `audit_entries` y `audit_seals`.
  - partición por `occurred_at`. La granularidad la propone el DBA analizando la data histórica de SmartSIG. En la reunión se inclinó por **año o periodo** en lugar de mes, porque las consultas se hacen por año (Oswaldo y Óscar);
  - clave `(audit_entry_id, occurred_at)`, porque en una tabla particionada toda clave única incluye la columna de partición;
  - índices según los filtros que más usa la UTI (usuario, año y API): `(actor_id, occurred_at)`, `(api, occurred_at)`, `(aggregate_type, aggregate_id)` y `correlation_id`;
  - la consulta siempre lleva un rango de fechas, para leer solo las particiones necesarias.

### 3.3 Permisos

| Rol | Permisos |
| :-- | :-- |
| Rol de base de datos de M0 | `USAGE` de `ssg_audit`; `SELECT` e `INSERT` en `audit_entries`, sin `UPDATE` ni `DELETE`; DML en `audit_policies`. No tiene `outbox_events` ni `inbox_events`: no publica eventos, y la clave de `audit_entries` hace de inbox (§3.5.3) |
| Rol de base de datos de cada API | **Ninguno sobre `ssg_audit`** |
| DBA | Archiva las particiones antiguas; nadie más borra registros de auditoría. Las particiones nuevas y los sellos los crean sus procedimientos `SECURITY DEFINER` (`pr_run_daily_maintenance`, `fn_seal`), que M0 ejecuta: M0 no tiene permisos de DDL (ajustado el 22/12/2026) |
| Usuario de RabbitMQ de cada API | Solo escribir en su exchange `smr.<api>.audit` |
| Usuario de RabbitMQ de M0 | Declarar y leer `smr.audit-monitoring.audit-entries` y enlazarla a los `smr.<api>.audit`. Nadie más puede enlazar colas a esos exchanges |

Los permisos de RabbitMQ (configurar, escribir y leer por expresión regular en el vhost `smr`) los configura infraestructura.

### 3.4 Mensaje de auditoría y protección de datos

- **Contrato `audit-entry.v1`:** lo define M0, el único consumidor, en `audit-monitoring-api/src/main/resources/asyncapi/audit-monitoring-audit-entries.yaml`, con las reglas de versionado de ADR-013 (un cambio compatible mantiene `v1`). **Desde la 2.0.0 (22/12/2026) el mensaje es la fila de `audit_outbox` en JSON** con los nombres de sus columnas, el formato que diseñó el DBA: todas las APIs tienen la misma tabla, el relay la publica sin sus columnas de control y M0 la pasa a `pr_register_entry` sin traducir campos.
- **Contenido:**
  - **en claro:** `event_id`, `entry_type`, `occurred_at`, `source_api`, `entity_id`, `correlation_id`, `trace_id`, el actor (`actor`, `actor_role`, `db_user`; ids opacos), el agregado (`aggregate_type`, `aggregate_public_id`, `business_action`, `version_from`, `version_to`), la petición (`route` con plantilla, `http_method`, `http_status`, `result_code`, `duration_ms`, `error_code`) y `details` (`actor_type`, `operation_id`, `client_id`, `on_behalf_of` y lo propio de cada tipo);
  - **también en claro, ya enmascarados en origen:** `changes` y `client_ip`.
- **Regla: la auditoría nunca protege un dato menos que su tabla de origen.** Se aplica en la API, antes de guardar la entrada (lo pedido en la reunión, como ADR-024 §3.2):
  - los **secretos** (contraseñas, tokens, códigos) nunca;
  - los **campos que la tabla guarda cifrados** (`*_enc`, ADR-030: documento, contactos, fecha de nacimiento, cuentas bancarias) **sí se auditan, pero sin su valor**: queda registrado que el campo cambió, quién y cuándo, y el valor se reemplaza por la marca `"changed"` (en las cuentas bancarias, los últimos 4 dígitos);
  - los **datos sensibles** (salud, discapacidad, ingresos, biométricos), incluidos los de los formularios de cada convocatoria, igual: se auditan ofuscados (`*****` o `"changed"`);
  - los demás datos personales, que la tabla guarda en claro (por ejemplo, el nombre), van en claro, porque sin ellos el registro no sirve;
  - la IP va en claro.
- **Sin cifrado del mensaje (ajustado el 21/12/2026, ADR-030 §5):** hasta esa fecha `changes` y `sourceIp` iban en un bloque `protected` con cifrado híbrido (AES-256-GCM por mensaje con la clave envuelta por la clave pública de M0). Se quitó porque, con el diseño del DBA, solo protegía frente a los administradores de RabbitMQ y del esquema de la API durante los 7 días del outbox, mientras M0 los guarda en claro de todos modos; a cambio exigía un par de claves con rotación, descifrado en M0 y cambiar `audit_outbox` (`changes` es `jsonb` de tipo arreglo y `client_ip` es `inet`). El riesgo real, que la auditoría exponga en claro lo que la tabla guarda cifrado, lo cubre la regla anterior.
- **Valor anterior de un campo cifrado:** si la UTI necesita comprobarlo, la API puede enviar en `changes` el `*_hash` del valor anterior y del nuevo (HMAC de ADR-030), que permite verificar un valor dado sin leerlo. Se decide al definir lo auditado de cada módulo (§3.6).
- **En `ssg_audit`**, M0 guarda `changes` y `source_ip` como llegan: solo M0 lee la tabla y la ventana exige el rol `smr-auditor`. Esto responde a la propuesta de Óscar: los valores protegidos no viajan ni se guardan legibles, y el resto solo lo ve el rol autorizado (la UTI).
- **Excepción acotada a ADR-013:** este mensaje no es un evento de integración. Va por un exchange propio, con un solo consumidor, y lleva datos personales solo con la protección de su tabla de origen.

### 3.5 Cómo envía cada API

#### 3.5.1 Cambios (`DATA_CHANGE`)

- **Puerto:** `AuditTrail` en `*-domain/port/`, con un `record` `AuditEntry` sin dependencias. Ni el dominio ni la aplicación conocen el mensaje ni el enmascarado.
- **Estado anterior (ajuste 1, §1.3):** el servicio de aplicación ya carga el agregado para aplicar el cambio, pero en otra transacción: el adaptador no lo tiene cuando actualiza. Por eso, en los agregados auditados, el puerto del repositorio recibe los dos estados (por ejemplo `update(CatalogItem previous, CatalogItem updated)`; en el alta, sin anterior).
  - El `UPDATE … WHERE … AND version = n - 1` (ADR-008) solo afecta la fila si nadie la cambió desde esa lectura. Si afecta una fila, el estado anterior es exactamente el que se cargó; si no afecta ninguna, responde `409` y no hay entrada.
  - No se relee el registro dentro de la transacción: sería otra consulta por escritura y no agrega garantía.
  - El adaptador compara las filas que persiste (`*Row`) de los dos estados, también las de las entidades hijas, y no los objetos de dominio: así audita lo que realmente se guarda.
- **Contexto de la petición (ajuste 2, §1.3):** `AuditContext` es un `ScopedValue` de Java 25 definido en `*-application` (JDK, sin Spring), con el actor (`actorType`, `actorId`, `clientId`, `onBehalfOf`), la IP de origen, la ruta con plantilla del contrato (`route`, nunca con valores), el método, el `operationId` y el `correlationId`.
  - El filtro de `*-api` lo llena con `ScopedValue.where(...).run(...)` al recibir la petición; como los hilos virtuales no comparten estado, cada petición ve solo el suyo y no hay variables de sesión de la conexión como en SmartSIG (§1.1).
  - Los consumidores de mensajes lo fijan con el actor `SERVICE` (el `producer` y el `onBehalfOf` del mensaje) y las tareas programadas con `SYSTEM`, sin IP ni ruta.
  - Si el adaptador no encuentra contexto, falla: un cambio auditado sin actor es un error de programación.
- **Adaptador:** en `*-infrastructure/persistence/`. Lo llama el adaptador de persistencia del agregado **dentro del mismo `@Transactional`** que el cambio, después de que el `UPDATE` afectó una fila:
  - toma solo los campos que cambiaron; un `UPDATE` sin cambios no genera entrada (el ruido de SmartSIG, §1.1);
  - no toma los campos técnicos del ingreso, que ya quedan como `SESSION` (ajustado el 21/12/2026, ADR-029 §3.7):
    - `app_user.last_login_at` (`AppUser`);
    - `failed_attempts`, `last_failed_at` y `locked_until` de `user_credential` (`UserCredential`).

    Cada adaptador declara esos campos excluidos por agregado. Si solo cambiaron campos excluidos, no hay entrada `DATA_CHANGE`, igual que un `UPDATE` sin cambios. Los demás cambios de esas tablas sí generan `DATA_CHANGE`: el estado de la cuenta, su tipo, su vínculo con la persona y el cambio de contraseña (el hash nunca va, §3.4). Un desbloqueo hecho a mano por un administrador tampoco es técnico y se audita como `DATA_CHANGE`.
  - toma el actor, la IP, la ruta con plantilla y el `correlationId` de `AuditContext` y los envía en la fila (`actor`, `client_ip`, `route`, `correlation_id`); `entity_id`, `db_user`, `actor_role` y `trace_id` los llena la base desde `util.set_context`;
  - aplica los valores protegidos (§3.4) y guarda la entrada en **`audit_outbox` del esquema de la propia API** (ADR-030; antes `outbox_events`);
  - si la transacción se revierte, no queda entrada.
- **Publicación:** el relay del outbox (ADR-011) publica en el exchange `direct` **`smr.<api>.audit`** con publisher confirms y con `mandatory`: un mensaje de auditoría sin ruta es un error de configuración (falta la cola de M0).
- **Qué se audita (regla opt-out, ajustada el 22/12/2026):** **todos los agregados de negocio que la API escribe**, obligatorios y opcionales; el filtro lo hace M0 (§3.6). Se mantienen las reglas de ADR-024 §3.7 dentro de cada agregado (los borradores que se autoguardan se auditan desde el envío) y los campos técnicos excluidos de este apartado.
  - Todo adaptador de persistencia de un puerto `*Repository` del dominio llama a `AuditTrail`, salvo que lleve `@AuditExempt` (`*-infrastructure/audit/`) con una de estas causas y su explicación:
    - `SYNCHRONIZED_COPY`: copia sincronizada de otro sistema o de otra API (metas de SIAF, catálogos de M01); la audita su dueño;
    - `READ_MODEL`: modelo de lectura o proyección que se reconstruye desde la fuente;
    - `TECHNICAL_DATA`: datos sin significado de negocio (estado interno de procesos, coordinación).
  - El volumen nunca es causa de exención: un agregado de negocio con mucho movimiento se envía igual, y la UTI lo quita en M0 si es opcional.
  - La regla ArchUnit `shouldAuditEveryAggregateRepositoryAdapter` de `service-template` rechaza el adaptador que no cumple. Las tablas técnicas de la plantilla (`outbox_events`, `audit_outbox`, `inbox_events`, `idempotency_keys`, `shedlock`) no tienen puerto `*Repository` y quedan fuera sin anotación.
- **Prohibido:** triggers, interceptores genéricos de MyBatis, la fila completa y el cuerpo de la petición.

#### 3.5.2 Peticiones de escritura (`WRITE_REQUEST`)

- **Para qué:** es la evidencia que pide la UTI ante un reclamo. Por ejemplo, un postulante dice que pulsó «enviar» antes del cierre y el sistema falló: la entrada muestra a qué hora llegó la petición, con qué resultado y su `correlationId` para buscar el error en CloudWatch.
- **Solo las que fallan (ajuste 3, §1.3):** respuestas `4xx` (salvo `401` y `403`, que van al logger `AUDIT`) y `5xx`. Una escritura exitosa ya deja su `DATA_CHANGE` con la IP y la ruta si el agregado se audita, y en todo caso queda en el logger `AUDIT` como en ADR-024 §3.3. Así el autoguardado de formularios de los cierres de convocatoria no llena el outbox ni `audit_entries`.
- **Quién lo escribe:** el filtro de `*-api`, al terminar la respuesta de cada `POST`, `PUT`, `PATCH` o `DELETE` que falló. Usa los mismos campos y exclusiones de ADR-024 §3.3: nunca cuerpos, parámetros de consulta, `Authorization`, cookies ni valores de datos.
- **Cómo:** en `audit_outbox` de su propio esquema, en una **transacción corta propia** fuera de la respuesta (hilo virtual), detrás de un **bulkhead** que acota su uso del pool de HikariCP. Si la petición falló, su transacción ya se revirtió, por eso no puede ir en ella.
- **Si falla el guardado o el bulkhead está lleno:** `log.warn` y la entrada sale por el logger `AUDIT` a CloudWatch con el mismo `event_id`. No se reingiere: queda en CloudWatch.
- **No es transaccional:** si la instancia cae antes de guardarla, la entrada se pierde. El registro confiable de los cambios es `DATA_CHANGE`.
- **Sin operación del contrato:** una escritura que no corresponde a ninguna operación (ruta inexistente) no tiene ruta con plantilla; va solo al logger `AUDIT`, para no guardar en la base una ruta con valores.
- **APIs sin outbox:** una API que no tiene `outbox_events` por su propio diseño (M10, ADR-023 §3.1) no lo crea solo para la auditoría: no tiene agregados auditados, y sus escrituras fallidas van solo al logger `AUDIT`.

#### 3.5.3 Consumo en M0

- Una cola quorum, `smr.audit-monitoring.audit-entries`, enlazada a cada `smr.<api>.audit`.
- Antes de insertar, M0 aplica la política (§3.6): una entrada `DATA_CHANGE` de un agregado opcional inactivo se confirma (ack) sin guardarla.
- M0 valida e inserta con `ssg_audit.pr_register_entry`, que usa `ON CONFLICT DO NOTHING` sobre `(source_event_id, occurred_at)`. Esa clave hace de inbox: una nueva entrega no duplica la entrada.
- **Mantenimiento (ajustado el 22/12/2026):** M0 ejecuta `fn_seal` cada 5 minutos y `pr_run_daily_maintenance` una vez al día (particiones a 12 meses y alerta). Son tareas de nivel 1 de ADR-012, en todas las instancias, sin ShedLock: `fn_seal` se serializa con `pg_advisory_xact_lock`. La verificación de sellos (`fn_verify_seals`) corre de noche. `v_partition_status` alimenta las alarmas.
- Ack manual después del commit; reintentos con `.retry` y `.dlq` (ADR-010); prefetch alineado con el pool de M0 (ADR-002).
- Un mensaje que no cumple el contrato va a la DLQ sin reintentos, con alarma.
- **Si M0 o `ssg_audit` no están disponibles, las APIs siguen funcionando:** los mensajes esperan en la cola o en el outbox y se insertan al volver. Solo se atrasa la ventana de monitoreo.

### 3.6 «Matricular» y «quitar» sin crear nada en la base

Reemplaza la pantalla de SmartSIG que generaba funciones y triggers (§1.1). Se activa por configuración y por datos, nunca con DDL:

- **Catálogo de agregados auditables por API:** cada API declara en `@ConfigurationProperties` validadas (`smr.audit.aggregates`) **todos sus agregados de negocio** (regla opt-out, §3.5.1), y por cada uno los campos protegidos (§3.4). Desde el 22/12/2026 la API no declara si un agregado es obligatorio: lo decide M0 (ver abajo).
  - **Obligatorios (no se pueden quitar):** los que tienen datos personales, roles y permisos, cuentas bancarias y operaciones con dinero (art. 46.3; ADR-024 §3.7). Las 37 tablas matriculadas en SmartSIG (§1.1) son el punto de partida.
  - **Opcionales:** los demás (por ejemplo, catálogos o configuración de formularios).
  - **Cuándo se define qué es obligatorio en cada módulo:** no se confirma antes con PROCIENCIA. Se registra en la configuración de M0 cuando el módulo ya está operativo, al iniciar sus pruebas, partiendo de §1.1 y de ADR-024 §3.7. La API no espera esa definición: envía todos sus agregados desde el primer día, y la UTI decide desde la pantalla de M0 qué opcionales siguen activos.
  - **Datos sensibles:** se auditan como cualquier otro campo del agregado, con el valor ofuscado (§3.4); no se excluyen de la auditoría. Qué campos son sensibles (discapacidad, salud, ingresos; art. 47.3, incluidos los de los formularios de cada convocatoria en M02) se marca en el catálogo de la API al iniciar las pruebas del módulo, sin confirmación previa de PROCIENCIA.
- **Política activa (`audit_policies`, en `ssg_audit`):** M0 guarda qué agregados opcionales están activos por API. La pantalla de «matricular» y «quitar» es suya (`PUT /v1/audit-policies/{api}/{aggregateType}`, rol `smr-auditor`), y cada cambio de la política queda en la propia auditoría (ver abajo).
- **La política se aplica en M0 (ajuste 4, §1.3), no en cada API:**
  - cada API envía siempre los `DATA_CHANGE` de todos los agregados de su catálogo. **Desde el 22/12/2026 el mensaje no dice si el agregado es obligatorio** (formato del DBA, §3.4): lo dice `audit_policies`;
  - **los obligatorios** los carga M0 desde su configuración (`smr.audit.mandatory-aggregates`, por API) en `audit_policies` al arrancar, con `is_mandatory` y `mandatory_reason`, sin borrar ni desactivar nada (`INSERT … ON CONFLICT DO UPDATE` que solo puede subir a obligatorio). **Ningún cambio de política puede dejar de auditar un obligatorio:** el `CHECK` `ck_audit_policies_mandatory` de la base exige `is_enabled` cuando `is_mandatory`;
  - M0 guarda los obligatorios y los opcionales activos, y descarta los opcionales inactivos al consumir (§3.5.3);
  - M0 lee la política de su propia tabla con una caché en memoria de vida corta (por ejemplo 30 s, en `@ConfigurationProperties`): un cambio se aplica en todas sus instancias dentro de ese plazo;
  - **agregados sin clasificar (decidido el 22/12/2026):** la primera vez que llega un agregado que no está en `audit_policies`, M0 **guarda la entrada** (es mejor auditar de más) y lo registra como opcional activo (`is_mandatory` = `false`, `is_enabled` = `true`, `INSERT … ON CONFLICT DO NOTHING`). Queda «sin clasificar» mientras nadie lo revise: `NOT is_mandatory AND updated_at IS NULL` (el trigger del DBA llena `updated_at` en cada cambio). La pantalla los muestra aparte para que la UTI decida si siguen activos. Así el catálogo se arma solo, sin coordinar despliegues;
  - sin evento `audit-policy.changed.v1`, sin consumidores en cada API y sin llamada a M0 al arrancar: M0 no publica nada, y las APIs no dependen de M0 para auditar.
- **Costo (revisado el 22/12/2026 con la regla opt-out):** los opcionales inactivos viajan igual por el outbox y la cola hasta M0, que los descarta sin escribir. Se midió el techo en la base local de SmartSIG (`public.tbl_audit_iud`, triggers que guardan una fila por cada fila cambiada):

  | Año | Filas | Tablas con trigger |
  | :-- | --: | --: |
  | 2024 (desde abril) | 1,1 millones | 107 |
  | 2025 | 8,6 millones | 145 |
  | 2026 (al 22/12) | 26,7 millones | 177 |

  Con 2026 como techo son unos 75 000 mensajes al día: menos de 1 por segundo en promedio y, con picos estimados de 20 a 50 veces el promedio, de 20 a 50 por segundo, muy por debajo de lo que soporta una cola quorum. En cada API es una inserción más en `audit_outbox` por cambio, que se limpia a los 7 días (ADR-014). SMR enviará menos que ese techo: una entrada por cambio de agregado (no por fila), solo los campos cambiados y sin tablas técnicas ni copias sincronizadas. Por eso el volumen no justifica no auditar un agregado de negocio. El autoguardado de borradores sigue sin auditarse hasta el envío (ADR-024 §3.7).
- La pantalla muestra, por API, el catálogo de agregados auditables con su estado, como la lista de tablas matriculadas de SmartSIG. Como M0 es dueño de `audit_policies`, cada cambio de la política lo inserta él mismo como `DATA_CHANGE` en `audit_entries`, en la misma transacción.

### 3.7 Lo que queda fuera de la base de auditoría

Acuerdo de la reunión: cada herramienta guarda lo suyo y la base no se llena de lo que ya registran CloudWatch y Cognito.

| Qué | Dónde | Quién lo escribe |
| :-- | :-- | :-- |
| Escrituras exitosas, lecturas de operaciones `x-smr-personal-data`, exportaciones y descargas (`x-smr-export`), `401` y `403` | Logger `AUDIT` → grupo de auditoría de cada API en CloudWatch (ADR-024 §3.3) | Filtro de `*-api` |
| Logs técnicos y errores del sistema | Grupo de logs de cada servicio, en JSON, con rotación | Logback de cada servicio |
| Fallas de procesamiento: mensaje en la DLQ, outbox en `DEAD` (ADR-011, ajustado por ADR-030), tarea programada con error, espera externa vencida (ADR-021, ADR-027) | Logs (`log.error` con componente, tipo de mensaje, id opaco, código de error e intentos; sin cuerpo ni traza con datos) y métricas Micrometer | El componente que detecta la falla |
| Renovaciones de sesión e intentos con cuentas inexistentes | Logger `AUDIT` de M01 → su grupo de auditoría en CloudWatch (ADR-029 §3.7). Los demás hechos de sesión van a `audit_entries` como `SESSION` (ajuste por ADR-030 §5) | M01 |
| Sentencias de personas conectadas directo a la base | Logs de PostgreSQL con pgAudit en CloudWatch, si infraestructura y el DBA lo activan | PostgreSQL |

- **M0 no lee CloudWatch:** no hay ingesta. La UTI consulta CloudWatch (Logs Insights) con un rol IAM de solo lectura, y une lo de ahí con `audit_entries` por el `correlationId`.
  - La base del DBA trae objetos para esa ingesta: `audit_ingestion_checkpoints`, las fuentes `COGNITO` y `DB`, el tipo `DIRECT_DB_ACCESS` y `source_ref`. Quedan como los estableció el DBA, sin uso (ADR-030 §5, punto 10, ajustado el 21/12/2026).
  - M0 no los llena y siempre guarda `source_event_id`.
- **Plazo legal:** el grupo `AUDIT` de cada API y el de Cognito deben conservar **al menos 2 años** (art. 46.3), en CloudWatch o exportados a S3. Lo confirma infraestructura. Los demás grupos usan la retención técnica que fije infraestructura.
- **Alertas por correo:** alarmas de CloudWatch que avisan por SNS a una lista de correo, configuradas por infraestructura. El código no usa el SDK de AWS: las métricas salen por Micrometer y los logs por el agente. Alarmas mínimas:
  - mensajes en una DLQ, incluida la de auditoría de M0;
  - eventos, tareas o entradas de auditoría del outbox en `DEAD`;
  - tasa de `5xx` por API sobre el umbral;
  - entradas de auditoría que salieron por el respaldo `AUDIT`;
  - profundidad o antigüedad de la cola `smr.audit-monitoring.audit-entries` sobre el umbral;
  - falta la partición siguiente de `audit_entries`.

### 3.8 Ventana de monitoreo

- **M0** expone `GET /v1/audit-entries` con filtros `entryType`, `actorId`, `api`, `aggregateType`, `aggregateId`, `correlationId`, `from` y `to` (obligatorios, con un rango máximo configurable), paginado. Rol `smr-auditor`, que se asigna solo a la UTI, y scope `smr-audit-monitoring/audit-entries:read`.
- Se publica en el gateway para la pantalla del frontend (ADR-022). Se marca `x-smr-personal-data` y su exportación `x-smr-export`: **consultar y exportar la auditoría también queda registrado**, en el logger `AUDIT` de M0.
- **Pestañas propuestas:**
  - **Actividad:** `DATA_CHANGE` y `WRITE_REQUEST`. Responde quién cambió un agregado, qué hizo una persona y qué pasó en una operación por su `correlationId`;
  - **Consumo de servicios externos:** el registro sigue en `provider_calls` de M10 (ADR-023) y en `siaf_calls` de M07 (ADR-027). M0 consume sus lecturas resumidas (`GET /v1/provider-usage-summaries`, mismo contrato en ambas) por REST con `client_credentials`. Así el frontend no necesita llegar a M10 ni a M07, que no se publican en el gateway;
  - **Políticas de auditoría:** matricular y quitar (§3.6).

  Los hechos de sesión (`SESSION`, ajuste por ADR-030 §5) sí se ven en esta ventana; las renovaciones, los accesos y las fallas se consultan en CloudWatch.
- **M09 no lee la auditoría.** Si necesita indicadores, M0 le entrega un resumen sin datos personales por una operación interna.
- **Retención:** `audit_entries`, al menos 2 años consultable (art. 46.3); el plazo total se confirma con PROCIENCIA. El DBA archiva las particiones antiguas.

### 3.9 Qué cambia y qué se mantiene

**De ADR-024:**

| ADR-024 | Con esta decisión |
| :-- | :-- |
| §3.1 y §3.2: `audit_records` en el esquema de cada API | Reemplazado: `DATA_CHANGE` por el outbox de cada API hacia `ssg_audit` de M0. Las reglas de qué auditar, quién arma la entrada y qué se protege se mantienen |
| §3.2: `GET /v1/audit-records` en cada API | Se retira: solo M0 consulta la auditoría |
| §3.3: accesos al logger `AUDIT` en CloudWatch | Se mantiene para escrituras exitosas, lecturas, exportaciones, `401` y `403`. Las escrituras que fallan pasan además a `WRITE_REQUEST` en `ssg_audit` |
| §3.4: sesiones en Cognito exportadas a CloudWatch | Reemplazado por ADR-029 y ADR-030 §5: las registra M01 como `SESSION` en `ssg_audit` (renovaciones e intentos con cuentas inexistentes en `AUDIT`) |
| §3.5: revisión semestral de privilegios en M01 | Se mantiene; cada cambio de rol va a `audit_entries` |
| §3.6: consulta consolidada de M09 por REST y CloudWatch | Reemplazado: M0 para la base (§3.8) y CloudWatch para lo demás (§3.7); M09 ya no participa |
| §3.7 y §3.8: agregados auditados y lo que no se replica de SmartSIG | Se mantienen; los agregados de §3.7 son el punto de partida de los obligatorios de §3.6, y la lista de cada módulo se registra al iniciar sus pruebas, no al diseñarlo |

**De ADR-023 (§3.5, lectura resumida):**

| ADR-023 | Con esta decisión |
| :-- | :-- |
| Consumidor de `GET /v1/provider-usage-summaries`: M09 (`reporting-ai`) | M0, con el scope `smr-external-integrations/provider-usage-summaries:read` en su cliente `client_credentials`, y `smr-siaf-integration/provider-usage-summaries:read` para la misma lectura de M07 (ADR-027 §3.6). M09 solo se agrega si aparece un reporte de negocio que lo necesite |
| El administrador consulta el consumo desde el frontend a través de M09 | Lo consulta en la ventana de M0 (§3.8) |
| Contrato, contenido sin datos personales, sin filas individuales y fuera del gateway | Se mantiene sin cambios |

**De ADR-010, ADR-011 y ADR-013 (excepciones acotadas):**
- ADR-010: además de `smr.<api>.events` y `smr.<api>.tasks`, cada API tiene el exchange `direct` `smr.<api>.audit`. Solo lleva mensajes `audit-entry.v1`, tiene un solo consumidor (M0) y nadie más puede enlazar colas a él.
- ADR-011:
  - §3.3: `mandatory` se usa también en `smr.<api>.audit`, no solo en `smr.<api>.tasks` (§3.5.1);
  - §3.2: las filas de `audit_outbox` llevan datos personales, pero nunca menos protegidos que en su tabla de origen: los campos `*_enc` y los sensibles van enmascarados (§3.4).
- ADR-013: el mensaje de auditoría lleva datos personales, con la misma regla (§3.4).

**Sin cambios en ADR-021 ni en ADR-023 §3.1:** M08 y M10 no crean `outbox_events` solo para la auditoría (§3.5.2).

### 3.10 Propuestas que no se adoptan

- **Escritura directa de cada API en `ssg_audit`** (primera versión de este ADR): no, por la opción A.
- **Lectura de CloudWatch, Cognito y pgAudit para guardarlos en `ssg_audit`** (primera versión): no; cada herramienta guarda lo suyo (§3.7).
- **Triggers:** no, por la opción F.
- **Vistas que unan tablas de varios esquemas:** no. La ventana solo lee `ssg_audit`, a través de M0.
- **Llamada síncrona de cada API a M0:** no, por la opción E.
- **Migrar la auditoría de SmartSIG:** no, como fija ADR-020. `bytsscom_auditoria` (con atribución de usuario no confiable, §1.1) y `tbl_audit_iud` (35 GB, sin el usuario real) quedan en el archivo de SmartSIG en solo lectura. Si PROCIENCIA pide verlas desde SMR, se decide aparte como datos de solo consulta, nunca mezcladas en `audit_entries`.

### 3.11 Desarrollo y pruebas

- La base local y la de Testcontainers incluyen `ssg_audit` desde los scripts que entrega el DBA, con los mismos permisos (solo el rol de M0).
- RabbitMQ local o en Testcontainers con la misma topología; un par de claves de prueba en el `backend-config` local, nunca el de producción.
- Sin M0 levantado, cada API funciona igual: sus mensajes quedan en el outbox o en la cola. La política de lo auditado no se consulta en las APIs (§3.6).
- En desarrollo el logger `AUDIT` sale por consola.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - una sola fuente de auditoría de cambios y escrituras, consultable con SQL;
  - ninguna API accede a otro esquema: se cumple la base de datos por servicio;
  - si M0 o su base fallan, las APIs siguen funcionando y su auditoría espera en el outbox o en la cola, sin perderse;
  - los picos se absorben en la cola;
  - sin triggers ni DDL desde la aplicación, y la base no carga con la lógica de comparar valores;
  - CloudWatch y Cognito guardan lo suyo y la base de auditoría queda más pequeña.
- **Riesgos / Compensaciones:**
  - **Retraso:** una entrada tarda segundos en verse en la ventana; no es un monitoreo en tiempo real.
  - **Claves:** si se pierde la clave privada de M0, los mensajes en tránsito quedan ilegibles. Se guarda con respaldo (KMS o `backend-config`) y se rota con versión.
  - **Outbox de cada API:** recibe una fila más por cada cambio auditado y por cada escritura que falla; la limpieza de ADR-014 (7 días para `PUBLISHED`) la mantiene acotada.
  - **`WRITE_REQUEST` puede perderse** si la instancia cae antes de guardarla.
  - **Escrituras exitosas fuera de la base:** las de agregados no auditados solo quedan en el logger `AUDIT` de CloudWatch; la ventana de M0 no las muestra.
  - **Opcionales inactivos viajan igual** hasta M0 (§3.6). Con la regla opt-out viajan todos los agregados de negocio; la carga medida (unos 75 000 mensajes al día como techo) es baja, y M0 descarta los inactivos sin escribir.
  - **Regla opt-out (22/12/2026):** un adaptador nuevo que olvide auditar falla en ArchUnit; la exención exige `@AuditExempt` con causa, visible en la revisión del PR. Los agregados «sin clasificar» aumentan al principio, y la UTI tiene que revisarlos en la pantalla de M0.
  - **Puertos de repositorio con dos estados:** en los agregados auditados, `update` recibe el anterior y el nuevo; el servicio debe pasar el que cargó, no uno reconstruido.
  - **DLQ de auditoría:** un mensaje ahí es una entrada que falta; requiere atención por su alarma y reproceso.
  - **Contrato compartido:** `audit-entry.v1` solo admite cambios compatibles; uno incompatible publica `v2` en paralelo (ADR-013).
  - **Consulta en dos lugares:** la ventana de M0 para cambios y escrituras, y CloudWatch para accesos, renovaciones y fallas, unidos por `correlationId`.
  - **Costo de CloudWatch:** conservar 2 años los grupos `AUDIT` y de Cognito tiene costo; exportarlos a S3 lo baja.
  - **Un servicio más que desplegar,** pequeño: consumo de la cola, política de lo auditado y consulta.
  - Sin librería común: el puerto, el adaptador, el enmascarado, el filtro y la política se agregan a `service-template` y cada API los copia.
- **Hecho (16 y 17/12/2026):**
  - aceptado el 16/12/2026;
  - ADR-024 marcado «Reemplazado en parte por ADR-026»; excepciones anotadas en ADR-010, ADR-011 y ADR-013, y en ADR-023 §3.5 el consumidor pasa a ser M0; M0 agregado al gateway en ADR-022;
  - glosario (`AuditEntry`, `AuditEntryType`, `AuditPolicy`), fila de M0 en `mapa-contextos.md` y reglas que describían ADR-024 (`infraestructura-persistencia-cache.md`, `resiliencia-seguridad-operacion.md` y `CLAUDE.md`) actualizados;
  - `service-template`: puerto `AuditTrail`, `AuditContext`, adaptador con el enmascarado (el cifrado que tenía se quita al adaptarla a ADR-030), filtro de `WRITE_REQUEST`, catálogo `smr.audit.aggregates`, relay del outbox (ADR-011) y exchange `smr.<api>.audit`, probado con RabbitMQ local;
  - solicitud al DBA de `ssg_audit` (`audit_entries`, `audit_policies`, particiones propuestas por año y permisos) en `docs/persistencia/solicitudes-dba.md` del repositorio `smr-audit-monitoring`, estado `Solicitada`;
  - contrato `audit-entry.v1` en `audit-monitoring-api/src/main/resources/asyncapi/audit-monitoring-audit-entries.yaml` del repositorio `smr-audit-monitoring` (17/12/2026), alineado con el mensaje que produce `service-template`.
- **Hecho (22/12/2026):** el DBA creó `ssg_audit` en la base `prociencia` v1.1.0 (particiones mensuales, sellos y `pr_register_entry`); la solicitud del 16/12/2026 quedó reemplazada por la base y el contrato pasó a `audit-entry.v1` 2.0.0 con el formato del DBA (ADR-030 §5, punto 13).
- **Hecho (22/12/2026, regla opt-out):** §3.5.1, §3.6 y §4 ajustados; en `service-template`, la anotación `@AuditExempt`, la regla ArchUnit `shouldAuditEveryAggregateRepositoryAdapter` con su prueba (`AuditCoverageRuleTest`) y los comentarios de `smr.audit.aggregates`; regla `infraestructura-persistencia-cache.md` y fila de ADR-026 en `adr-resumen.md` actualizadas. Las APIs ya creadas (M01) copian la anotación y la regla al sincronizar con la plantilla.
- **Pendientes:**
  - con el DBA, solo texto y restricciones: corregir los comentarios de `audit_policies` (punto 11), `audit_outbox.changes` y `fn_seal` (punto 13), y aceptar `M11` en el `CHECK` de `source_api` (punto 1);
  - en `service-template` (el formato del DBA y el relay sobre `audit_outbox` ya están, 22/12/2026):
    - que el DBA cree `audit_outbox` y las funciones `util.*` en la base local de la plantilla, para probar el flujo completo; hasta entonces las escrituras de `CatalogItem` responden `500`;
    - registrar en el logger `AUDIT` las lecturas de operaciones `x-smr-personal-data` y `x-smr-export` (§3.7; hoy el filtro solo cubre las escrituras);
    - prueba de contrato que valide el mensaje serializado contra `audit-entry.v1` 2.0.0;
    - métricas del relay para las alarmas de §3.7;
  - construir M0 `audit-monitoring` a partir de `service-template`:
    - consumidor de `smr.audit-monitoring.audit-entries` con `pr_register_entry` y la política (§3.6);
    - carga de los obligatorios desde la configuración al arrancar;
    - `fn_seal` cada 5 minutos y `pr_run_daily_maintenance` diario;
    - contrato OpenAPI con la pantalla de política y la ventana `GET /v1/audit-entries` (`smr-auditor`);
    - `audit-monitoring.properties` en `backend-config` con `svc_m00_audit` y la base `prociencia`;
    - el consumo de servicios externos de la ventana espera a M10 y M07 (`provider-usage-summaries`);
  - con infraestructura:
    - usuarios y permisos de RabbitMQ, exchanges `smr.<api>.audit` y la cola de M0 con su DLQ;
    - retención de 2 años de los grupos `AUDIT` y de Cognito (este último solo para aplicaciones, ADR-029);
    - lista de correo y umbrales de las alarmas;
    - activar o no pgAudit;
  - plazo total de `audit_entries` y del archivo de particiones, con PROCIENCIA.

  La exportación de `userAuthEvents` de Cognito ya no cubre a los usuarios (ADR-029: sus sesiones las registra M01 como `SESSION`), así que deja de ser pendiente de esta decisión.

  La lista de agregados auditados y el inventario de datos sensibles no son pendientes con PROCIENCIA: se definen al iniciar las pruebas de cada módulo (§3.6).
- **Verificación:**
  - **ArchUnit:**
    - ninguna clase de `*-domain` o `*-application` conoce el mensaje ni el enmascarado;
    - `AuditContext` vive en `*-application` y solo `*-api` y `*-infrastructure` lo fijan;
    - no existe ningún `Interceptor` de MyBatis que escriba auditoría.
  - **Revisión de mappers (`@auditor-archunit`):** fuera de M0, ningún XML menciona `ssg_audit`.
  - **Pruebas del adaptador:**
    - si la transacción se revierte, no queda mensaje en el outbox;
    - solo los campos modificados, comparando el estado anterior recibido con el nuevo;
    - un `UPDATE` sin cambios no genera entrada;
    - un conflicto de versión (`409`) no genera entrada;
    - sin `AuditContext`, el adaptador falla;
    - los secretos nunca aparecen;
    - el cambio de un dato sensible o de una cuenta genera entrada, con el valor enmascarado;
    - el mensaje serializado no contiene en claro ningún valor de `changes` ni la IP.
  - **Pruebas del filtro:**
    - una escritura que termina en `422` o `500` genera su `WRITE_REQUEST`;
    - una escritura exitosa no genera `WRITE_REQUEST` y va al logger `AUDIT`;
    - una lectura `x-smr-personal-data` y un `403` van al logger `AUDIT` y no al outbox;
    - el filtro llena `AuditContext` con el actor, la IP y la ruta;
    - ninguna entrada tiene cuerpo, parámetros ni `Authorization`.
  - **Pruebas de M0:**
    - una nueva entrega del mismo mensaje no lo duplica;
    - un mensaje con una versión de clave desconocida va a la DLQ;
    - el rol de base de datos de otra API no puede leer ni insertar en `audit_entries`.
  - **Pruebas de la política:**
    - M0 guarda un agregado obligatorio aunque la política diga lo contrario;
    - M0 descarta un opcional inactivo y guarda uno activo;
    - un agregado nuevo se registra en `audit_policies` con su estado por defecto;
    - un cambio de política queda como `DATA_CHANGE` en `audit_entries`.
