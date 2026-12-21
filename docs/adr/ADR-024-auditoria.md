# ADR-024: Auditoría híbrida: cambios en el esquema de cada API, accesos en CloudWatch y sesiones en Cognito

- **Estado:** Aceptado
- **Reemplazado en parte por ADR-026 (16/12/2026):** los cambios ya no se guardan en `audit_records` de cada API (§3.1, §3.2) ni se consultan desde M09 (§3.6); van por outbox y cola a `ssg_audit.audit_entries`, cuyo único dueño es M0. Siguen vigentes los accesos en el logger `AUDIT` (§3.3) y los criterios de qué se audita (§3.7). Por ADR-028, la descarga de documentos es de M11 `document-management`.
- **Ajustado por ADR-029 (aceptado el 21/12/2026):** las sesiones de usuario ya no las registra Cognito: las registra M01 en el logger `AUDIT` (ADR-029 §3.7). Cognito solo registra los accesos de las aplicaciones. Reemplaza §3.4.
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:** todas las APIs de M01 a M09:
  - `*-api`: filtro de auditoría de accesos y extensiones del contrato;
  - `*-infrastructure`: registro de cambios en los adaptadores de persistencia;
  - `*-bootstrap`: logger de auditoría.

  Además, `platform-security` (M01), por la revisión de privilegios, y `reporting-ai` (M09), por la consulta consolidada y las exportaciones.
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

La auditoría de SMR se diseña desde cero. ADR-020 decidió que `bytsscom_auditoria` no se migra ni sirve de base.

### 1.1 Qué guarda hoy SmartSIG (base local, diciembre de 2026)

| Mecanismo | Qué guarda | Problema |
| :-- | :-- | :-- |
| `public.tbl_audit_iud`, llenada por la función de trigger `change_trigger` en 572 tablas | La fila completa antes y después (JSON) de cada `INSERT`, `UPDATE` y `DELETE`. Son 35 GB y 33,6 millones de filas desde julio de 2024 | En `who` queda el rol de la base de datos (`bytsscom_bytsig`), no la persona: no dice quién hizo el cambio. Gran parte es ruido de borrar y reinsertar: unos 8,8 millones de altas y bajas en `proyecto_actividad_periodo`, más `certificado_clasif` y `certificado_secuencia`. Un `UPDATE` de `proyecto` ocupa unos 10 KB. |
| `bytsscom_auditoria.aud_transaction`, `aud_table` y `aud_data` (opción «Seguridad › Auditoría») | `AuditFilter` (librería `core`) registra cada petición que no es `GET`: usuario, persona, IP, ruta y duración. La captura del cuerpo (`body_data`) está comentada en el código actual, así que no se guarda (corregido el 16/12/2026; detalle en ADR-026 §1.1). Los cambios por columna salen de triggers que se registran por tabla desde la pantalla | El cambio puede quedar a nombre de otro usuario, porque el id de la transacción se guarda en la sesión de una conexión del pool (ADR-026 §1.1). La pantalla crea los triggers ejecutando DDL armado como texto (`@Update("${text}")` en `AuditoriaMapper` de `core.api`). |
| `bytsscom_bytsig.historico_consultas_servicio` | Consumo de DINA, CV-DINA, RENIEC y SUNAT | Ya resuelto por ADR-023. No se migra. |
| `bytsscom_bytcore.authlog` | Eventos de inicio de sesión | 4 filas, y ningún código la escribe. **No se registran los inicios de sesión ni los intentos fallidos.** |
| Lecturas y exportaciones | — | **No se registran.** No se sabe quién consultó a una persona o un proyecto, ni quién exportó datos. |

### 1.2 Qué pidió el equipo (reunión de coordinación del 15/12/2026)

1. Separar los logs técnicos de la auditoría.
2. Peticiones y errores en CloudWatch; valor anterior y nuevo de los cambios en la base de datos.
3. Consumo de servicios externos sin las respuestas (ya cubierto por ADR-023).
4. Intentos de inicio de sesión fallidos y posibles intrusiones.
5. Quién consultó un proyecto, una persona o una empresa, o intentó entrar a una opción sin permiso.
6. No repetir el crecimiento de la base: solo las tablas principales.
7. Consulta fácil para soporte y monitoreo.

### 1.3 Qué exige la norma (Ley 29733 y su reglamento, D.S. 016-2024-JUS, vigente desde marzo de 2025)

- **Art. 46.1 del reglamento:**
  - gestión de accesos desde el alta hasta la baja del usuario;
  - identificación y autenticación;
  - gestión de privilegios, con verificación periódica «en un intervalo mínimo de tiempo semestral».
- **Art. 46.3:** registros que evidencien las interacciones con los datos: «cuentas de usuario con acceso al sistema, horas de inicio y cierre de sesión y acciones referidas a procesamiento, visualización, modificación, eliminación, importación y exportación de datos personales». Estos registros:
  - se conservan por un **mínimo de dos (2) años**;
  - los de los operadores deben generarse de manera continua y estar **«disponibles de manera inmediata»**.
- **Art. 46.4:** medidas que impidan copias no autorizadas de documentos con datos personales.
- **Art. 47.3:** inventario de datos personales y de sistemas, que indique cuáles son sensibles.
- **Art. 34:** un incidente que exponga datos sensibles se notifica a la Autoridad en un máximo de 48 horas.
- **Infracción grave:** tratar datos sensibles que no sean necesarios, pertinentes ni adecuados para su finalidad.
- **Datos sensibles:**
  - en la ley (art. 2.5): incluyen los ingresos económicos;
  - en el reglamento (art. 2.6): salud, discapacidad, vida familiar, datos biométricos y otros análogos.

### 1.4 Restricciones de la arquitectura

- Cada API tiene su esquema, y nadie lee esquemas ajenos.
- El backend no crea triggers: solo DML (ADR-003).
- Los eventos no llevan datos personales (ADR-013).
- Los inicios de sesión los maneja Cognito, y SMR nunca ve una contraseña (ADR-015).
- El gateway ve todas las peticiones, pero no registra cuerpos (ADR-022).
- Los logs técnicos son JSON sin datos personales, con `correlationId`.

## 2. Opciones Evaluadas

1. **Opción A: todo en tablas de cada API**, en la misma transacción.
   - A favor: no se pierde nada.
   - En contra:
     - repite el volumen de SmartSIG, porque las peticiones y lecturas son muchísimas;
     - ver lo que hizo un usuario obliga a consultar nueve APIs.
2. **Opción B: todo en CloudWatch.**
   - A favor: la base no crece.
   - En contra:
     - no es transaccional: puede registrar un cambio revertido o perder uno;
     - los valores anteriores y nuevos con datos personales quedarían fuera de la base, con su control de acceso.
3. **Opción C: auditoría central por eventos** (outbox → esquema `ssg_audit`).
   - A favor: un solo lugar de consulta.
   - En contra:
     - datos personales en el broker (excepción a ADR-013);
     - mucho más tráfico en el outbox y RabbitMQ;
     - el volumen crece igual, solo que concentrado.
4. **Opción D (Elegida): híbrida por tipo de registro**, unida por el `correlationId`:
   - cambios de datos en el esquema de cada API, en la misma transacción;
   - accesos, lecturas y exportaciones en CloudWatch;
   - sesiones en Cognito;
   - consumo de proveedores en M10 (ADR-023);
   - logs técnicos en CloudWatch.

**Propuestas de la reunión que se descartan:**
- **Interceptor genérico de MyBatis:** no distingue un cambio de negocio y termina auditando todas las tablas, como SmartSIG.
- **Base de datos no relacional:** agrega una tecnología que la arquitectura no tiene, y la opción D ya saca el volumen de la base.
- **Archivos de log en el almacenamiento de adjuntos:** mezcla auditoría con documentos. CloudWatch ya exporta a S3.

## 3. Decisión Tomada

### 3.1 Qué se registra y dónde

| Registro | Dónde | Retención | Cubre |
| :-- | :-- | :-- | :-- |
| **Cambios de datos** (`AuditRecord`) | Tabla `audit_records` en el esquema de cada API, en la misma transacción que el cambio | Mínimo 2 años consultable (art. 46.3); el plazo total se confirma con PROCIENCIA | Modificación, eliminación e importación |
| **Accesos** (`AccessAuditEntry`) | CloudWatch, grupo de logs de auditoría por API, separado del técnico | Mínimo 2 años consultable en CloudWatch (731 días); después, exportación a S3 | Visualización, exportación, escrituras, `401` y `403` |
| **Sesiones** | Cognito, con sus eventos de autenticación exportados a CloudWatch | Mínimo 2 años | Inicio y cierre de sesión, intentos fallidos, cambios de contraseña y MFA |
| **Consumo de proveedores** | `ssg_external` (ADR-023) | 13 meses (no lleva datos personales) | Llamadas a RENIEC, SUNAT, DINA y otros |
| **Logs técnicos** | CloudWatch, grupo técnico | La que defina infraestructura | Errores y diagnóstico. No es auditoría |

### 3.2 Cambios de datos: `audit_records` en cada API

- **Qué se audita:** solo los agregados de una lista declarada por módulo, nunca todas las tablas. Entran:
  - los que tienen datos personales;
  - los que tienen montos;
  - los que reciben decisiones (aprobar, observar, seleccionar);
  - roles y permisos.

  La lista inicial está en §3.7 y se valida al diseñar cada módulo. Los borradores que se autoguardan, como el formulario de postulación en `DRAFT`, no se auditan por campo: se auditan el envío y los cambios posteriores a él.
- **Quién lo escribe:** el **adaptador de persistencia** de `*-infrastructure`, en la **misma transacción** del cambio. Ya carga el registro anterior por el bloqueo optimista (ADR-008), compara los dos estados y guarda **solo los campos que cambiaron**. El caso de uso pasa el actor, que ya viene en el comando (`resiliencia-seguridad-operacion.md` §2). Ni el dominio ni la aplicación conocen la tabla.
- **Prohibido:** triggers, interceptores genéricos de MyBatis y guardar la fila completa o el cuerpo de la petición.
- **Columnas (propuesta al DBA):**

  | Columna | Contenido |
  | :-- | :-- |
  | `audit_record_id` | Identificador |
  | `aggregate_type`, `aggregate_id` | Agregado y su id (ej. `Submission`, 123) |
  | `aggregate_version` | Versión resultante |
  | `action` | `CREATE`, `UPDATE`, `DELETE` o la acción de negocio en inglés (`SUBMIT`, `APPROVE`, `REASSIGN`) |
  | `operation_id` | `operationId` del contrato, o el evento o tarea que originó el cambio |
  | `actor_type` | `USER`, `SERVICE` (`client_credentials`) o `SYSTEM` (tarea programada) |
  | `actor_id` | `sub` del token (usuario) o `client_id` (servicio) |
  | `on_behalf_of` | Persona por la que actúa un servicio (M08 completa una tarea humana, ADR-021) |
  | `changes` | JSON con los campos cambiados: `[{ "field", "old", "new" }]` |
  | `correlation_id` | `X-Correlation-Id` |
  | `occurred_at` | Fecha y hora (UTC) |
- **Valores protegidos dentro de `changes`:**
  - **secretos** (contraseñas, tokens): nunca;
  - **datos sensibles** (salud, discapacidad, biométricos) **y números de cuenta bancaria**: el valor enmascarado (ej. últimos 4 dígitos) o solo la marca `"changed"`;
  - los demás datos personales se guardan, porque sin ellos el registro no sirve para saber qué cambió. Por eso la tabla se consulta solo con permiso de auditoría.
- **Particiones:** el DBA particiona por mes (`occurred_at`). Pasado el plazo en línea, el DBA archiva las particiones según la política que confirme PROCIENCIA. El backend no borra registros de auditoría.
- **Lectura:** `GET /v1/audit-records`, con filtros `aggregateType`, `aggregateId`, `actorId`, `from` y `to`, scope `smr-<api>/audit-records:read` y rol `smr-auditor`. No se publica para el frontend en el gateway (`x-smr-internal`, ADR-022): la consume M09 (§3.6).

### 3.3 Accesos: `AccessAuditEntry` en CloudWatch

- **Quién lo escribe:** un filtro en `*-api`, después de la autenticación y al terminar la respuesta. Escribe una entrada JSON en el logger `AUDIT`, que va a un **grupo de logs de auditoría por API**, separado del técnico.
- **Qué se registra:**
  - toda escritura (`POST`, `PUT`, `PATCH`, `DELETE`);
  - todo `401` y `403`;
  - toda lectura de una operación marcada **`x-smr-personal-data: true`** en el contrato (visualización de datos personales);
  - toda operación marcada **`x-smr-export: true`** (reportes y descargas de archivos con datos personales);
  - la descarga de documentos de `document` (M01).

  Las lecturas sin datos personales (catálogos, listas públicas) no se registran aquí; tienen métricas técnicas.
- **Campos:**
  - `timestamp`, `api`, `operationId`, `method`;
  - `resourceType` y `resourceIds`: ids opacos, incluidos los devueltos por una búsqueda o un listado de personas, hasta el tamaño de página;
  - `actorType`, `actorId` (`sub`), `clientId`;
  - `sourceIp`, tomada de `X-Forwarded-For` puesto por el gateway;
  - `status` y `outcome` (`SUCCESS`, `DENIED`, `NOT_FOUND`, `INVALID`, `ERROR`);
  - `resultCount` en búsquedas y exportaciones;
  - `durationMs` y `correlationId`.
- **No se registran nunca:**
  - cuerpos;
  - parámetros de consulta (pueden llevar criterios de búsqueda);
  - `Authorization` y cookies;
  - nombres, documentos, correos ni valores de datos.

  El cuerpo de la petición que proponía la reunión se reemplaza por los campos cambiados de `audit_records`, que es lo que sirve para auditar.
- **Consulta inmediata:** con CloudWatch Logs Insights se ve todo lo que hizo un usuario en las nueve APIs, y con el `correlationId` se llega al cambio en `audit_records` y a la llamada a un proveedor en ADR-023.
- **Protección:**
  - leer el grupo de auditoría requiere un rol IAM propio;
  - nadie del equipo de desarrollo puede borrarlo ni cambiar su retención;
  - lo configura infraestructura.
- **No es transaccional:** se escribe al terminar la respuesta, con su resultado. Si la transacción falló, queda con `outcome` de error. El registro confiable de los cambios es `audit_records`.
- **En desarrollo y pruebas:** el logger `AUDIT` sale por consola, como el técnico.

### 3.4 Sesiones: Cognito

> **Reemplazado por ADR-029 §3.7:** las sesiones de usuario las registra M01 en el logger `AUDIT`; Cognito solo registra las aplicaciones.

- **Qué registra Cognito:** los inicios de sesión, los intentos fallidos, los bloqueos, los cambios de contraseña y de MFA y el cierre de sesión. SMR no ve las credenciales (ADR-015).
- **Requisitos para infraestructura:**
  - exportar los eventos de autenticación de Cognito a CloudWatch, con al menos 2 años de retención;
  - alarmas por intentos fallidos repetidos de una misma IP o cuenta.

  Falta confirmar con infraestructura qué plan de Cognito habilita ese registro (protección contra amenazas).
- **Cierre de sesión:** el frontend debe cerrar la sesión en Cognito (*sign-out* global o revocación del token), para que quede el evento y el *refresh token* deje de servir.
- **Lo que registran las APIs:** los tokens inválidos o vencidos que llegan a ellas quedan como `401` en el registro de accesos (§3.3).

### 3.5 Revisión semestral de privilegios (art. 46.1)

- **Qué ofrece M01** (`access`): un reporte de usuarios con sus grupos `smr-<role>`, su fecha de alta, su último inicio de sesión (de Cognito) y su estado. Con ese reporte, PROCIENCIA revisa los privilegios al menos cada seis meses.
- **Qué se registra:** la revisión misma y cada alta, baja o cambio de rol, en `audit_records` de M01.

### 3.6 Consulta consolidada

- **Qué ofrece M09 (`reporting-ai`):** la consulta de auditoría para soporte y auditores (rol `smr-auditor`), con dos fuentes:
  - el `GET /v1/audit-records` de cada API, por REST con `client_credentials`;
  - el grupo de auditoría de CloudWatch, por su ACL con un rol IAM de solo lectura.
- **Consultar la auditoría también queda auditado:** las consultas de M09 se registran en su propio grupo de auditoría.
- **Soporte técnico** puede usar CloudWatch Logs Insights directamente, con el mismo rol de auditoría.

### 3.7 Agregados auditados (lista inicial, se valida al diseñar cada módulo)

| Módulo | Agregados |
| :-- | :-- |
| M01 | `Person`, `Institution`, `BankAccountDetails`, `User` y sus roles, `SignatureRequest`, `DocumentType` |
| M02 | `Contest` y sus partes que afectan la evaluación (cartilla, umbral, cuota), `Submission` (envío y cambios posteriores), `Evaluation`, `EvaluationObservation`, `EvaluationQualityControl`, `PanelistReview`, `FundingDecision`, `EvaluatorPaymentList` |
| M03 | `GrantAgreement`, `Project` (datos de contrato y responsables), `Milestone`, `DisbursementRequest`, `ExtensionRequest`, `ChangeRequest`, `Refund` |
| M04 | `Reconciliation`, `BalanceReduction`, `ExchangeRateAdjustment` |
| M05 | `PlanItem`, `BudgetAllocation`, `BudgetReprogramming`, `BudgetModificationNote` |
| M06 | `BudgetCertification`, `AnnualCommitment`, `MonthlyCommitment`, `Accrual`, `Payment` |
| M07 | Operaciones enviadas a SIAF y su resultado |
| M08 | Decisiones de las tareas humanas (quién decidió qué y cuándo) |
| M09 | Configuración de reportes |

### 3.8 Lo que no se replica de SmartSIG

- triggers en todas las tablas;
- la fila completa por cambio;
- el rol de la base de datos como «quién»;
- el cuerpo completo de las peticiones;
- DDL ejecutado desde la aplicación.

Se avisa a PROCIENCIA de dos riesgos de SmartSIG:
- `AuditoriaMapper` ejecuta DDL armado como texto;
- el id de la transacción de auditoría se guarda en la sesión de la conexión, así que un cambio puede quedar a nombre de otro usuario (ADR-026 §1.1). La columna `aud_transaction.body_data` existe, pero el código actual no la llena.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - se cumple el art. 46.3 en las lecturas, las exportaciones y las sesiones, que SmartSIG no registra;
  - la base de datos guarda solo los cambios de los agregados declarados, y solo los campos que cambiaron;
  - el volumen alto (accesos) va a CloudWatch;
  - con el `correlationId` se puede seguir una operación de punta a punta.
- **Riesgos / Compensaciones:**
  - `audit_records` crece con el uso: la partición por mes y el archivo son obligatorios;
  - el registro de accesos puede perder entradas si falla el envío de logs (aceptado: el cambio de datos sí queda en la base);
  - marcar bien `x-smr-personal-data` y `x-smr-export` en cada contrato es responsabilidad del equipo, y se revisa en cada PR;
  - el costo de retener 2 años en CloudWatch lo estima infraestructura.
- **Pendientes:**
  - plazo total de `audit_records` y del archivo en S3, con PROCIENCIA (normas de control gubernamental);
  - plan de Cognito para exportar sus eventos, con infraestructura;
  - inventario de datos sensibles por convocatoria (art. 47.3): discapacidad, salud, ingresos;
  - pedir `audit_records` con `/solicitud-dba` al crear cada API.
- **Verificación:**
  - **ArchUnit:**
    - ningún mapper de `audit_records` fuera de `*-infrastructure`;
    - no existe ningún `Interceptor` de MyBatis que escriba auditoría.
  - **Pruebas unitarias del adaptador:**
    - un cambio guarda solo los campos modificados;
    - los secretos nunca aparecen;
    - los datos sensibles y los números de cuenta quedan enmascarados.
  - **Prueba de integración:** si la transacción se revierte, no queda registro en `audit_records`.
  - **Pruebas del filtro:**
    - una lectura marcada `x-smr-personal-data` genera una entrada;
    - un `403` genera una entrada;
    - la entrada no contiene cuerpo, parámetros de consulta ni `Authorization`.
  - **`/analisis-impacto-contrato`:** las operaciones con datos personales o exportaciones llevan su extensión.
