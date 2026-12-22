---
paths:
  - "**/*-infrastructure/**"
---

# Reglas de Persistencia (MyBatis), Caché (Redis) y Concurrencia E/S

Todo acceso a base de datos relacional, caché distribuida y clientes HTTP externos pertenece **exclusivamente** a `*-infrastructure`. Está prohibido filtrar anotaciones de Spring Cache (`@Cacheable`, `@CacheEvict`) o Redis hacia `*-domain` o `*-application`.

## 1. Persistencia Relacional con MyBatis (Solo DML, Vistas y Rutinas — Cero DDL)

- **Restricción estricta de permisos de BD (Rol Backend vs. DBA):**
  - El microservicio opera exclusivamente con permisos de datos: `SELECT` (tablas y vistas), `INSERT`, `UPDATE`, `DELETE` y ejecución (`CALL` / `SELECT`) de funciones y procedimientos almacenados existentes.
  - **Prohibido** generar scripts DDL (`CREATE TABLE`, `ALTER TABLE`, `DROP`, `CREATE VIEW`, `CREATE PROCEDURE`, `CREATE FUNCTION`, `TRUNCATE`) ni ejecutar migraciones desde el backend. **Única excepción:** el script propuesto de `/solicitud-dba`, como bloque ` ```sql ` en `<servicio>/docs/persistencia/solicitudes-dba.md` (referencial, nunca ejecutado por el backend ni guardado como `.sql`).
  - Si un requerimiento necesita nuevas tablas, columnas, índices, vistas o procedimientos, **detén la implementación de persistencia y genera una solicitud técnica para el DBA** especificando el contrato de datos requerido (nombre de objeto, columnas/tipos esperados, parámetros de entrada/salida) y su script propuesto.
- **Seguridad SQL en MyBatis:**
  - Todo SQL vive en XML bajo `src/main/resources/mapper/` (sin `@Select`/`@Insert`/`@Update` en las interfaces Mapper).
  - Prohibido usar `${...}` en archivos XML de MyBatis (ni concatenación de variables en _Text Blocks_ `"""`); usa exclusivamente `#{...}`.
  - Evita `SELECT *` tanto en tablas como en vistas; declara columnas explícitas y mapea mediante `<resultMap>`.
  - Para llamadas a procedimientos almacenados en XML, usa `<select statementType="CALLABLE">` o `<update statementType="CALLABLE">` con modos `IN`, `OUT`, `INOUT` explícitos.
- **Transacciones y concurrencia:**
  - `@Transactional` se coloca en el adaptador de `*-infrastructure` (nunca en `*-application`); agrupa en un mismo método las escrituras que deben ser atómicas (agregado + `outbox_events` o `audit_outbox`).
  - **Contexto de la transacción (ADR-030):** toda transacción empieza con `SELECT util.set_context(entidad, usuario, request_id, trace_id, rol)`; sin contexto la base no devuelve filas (no falla: devuelve vacío). Lo fija un componente de `*-infrastructure` en la misma conexión y transacción, antes de la primera sentencia: entidad de `smr.entity-id`, usuario de `AuditContext` (actor del sistema o servicio en consumidores y tareas), `request_id` = `correlationId`, `trace_id` de OpenTelemetry. Si la transición exige motivo, antes del `UPDATE` va `SELECT set_config('app.justification', #{justification}, true)`.
  - **Bloqueo optimista con `row_version` (ADR-030):** `UPDATE ... WHERE id = #{id} AND row_version = #{rowVersion}`; si `rowsAffected == 0` lanza `ConcurrencyConflictException` (de `*-domain`), que `*-api` traduce a `409`. En el dominio y en la API el campo sigue siendo `version`; el `<resultMap>` lo traduce.
  - **Columnas estándar (ADR-030):** toda tabla de negocio tiene `id` (interno, nunca sale del servicio), `public_id` (el que va a la API, eventos, colas y auditoría) y `entity_id`. Lo de otro servicio se guarda como `<nombre>_public_id`, sin FK ni consultas entre esquemas. `public_id` (`uuid`) lo genera la base y se lee con `RETURNING`; `entity_id`, `created_*`, `updated_*` y `row_version` los llena un trigger, así que el `INSERT`/`UPDATE` de MyBatis no los envía (salvo `row_version` en el `WHERE`).
  - **Datos personales cifrados (ADR-030):** se guardan en columnas `*_enc` cifradas por el adaptador (AES-GCM con versión de clave) y se buscan por `*_hash` (HMAC con clave, sobre el valor normalizado), nunca en claro; el dominio trabaja con el valor en claro. Claves en `backend-config` en local y en Secrets Manager o KMS en QA y producción.
- **Todo agregado de negocio se audita (regla opt-out, ADR-026 §3.5.1 y §3.6):** el adaptador de persistencia de cada puerto `*Repository` del dominio llama a `AuditTrail` y su agregado va en `smr.audit.aggregates`; qué se guarda lo decide M0 con `audit_policies`, no la API. La única excepción es `@AuditExempt` en el adaptador, con causa `SYNCHRONIZED_COPY` (copia de otro sistema o de otra API), `READ_MODEL` (proyección) o `TECHNICAL_DATA` y su explicación; el volumen nunca es causa. ArchUnit lo verifica (`shouldAuditEveryAggregateRepositoryAdapter`).
- **Registro de cambios (ADR-026, reemplaza a ADR-024 §3.1):** En los agregados auditados (`smr.audit.aggregates`), el puerto del repositorio recibe el estado anterior (el que cargó el servicio, garantizado por el bloqueo optimista) y el nuevo. Después de que el `UPDATE` afectó una fila, y dentro del mismo `@Transactional`, el adaptador `AuditTrail` compara las filas persistidas (`*Row`) de ambos estados, toma solo los campos cambiados, el actor, la IP y la ruta de `AuditContext` (`ScopedValue`), aplica los valores protegidos y guarda la entrada como fila de `audit_outbox` del esquema propio (ADR-030, `AuditOutboxRowFactory` de `service-template`: `actor`, `client_ip`, `correlation_id` y `route` con plantilla salen de `AuditContext`; `entity_id`, `db_user`, `actor_role` y `trace_id` los llena la base desde `util.set_context`; los campos con el nombre de la columna; tipo de actor, `operation_id`, `client_id` y `on_behalf_of` en `details`); el relay publica la fila tal cual, sin sus columnas de control, como mensaje `audit-entry.v1`, en `smr.<api>.audit` y M0 `audit-monitoring` lo inserta en `ssg_audit.audit_entries`. Un `UPDATE` sin cambios o un `409` no generan entrada; sin `AuditContext` el adaptador falla. Secretos nunca; la auditoría nunca protege un dato menos que su tabla: los campos `*_enc` y los datos sensibles van como `"changed"` (cuentas bancarias: últimos 4 dígitos) y los `*_hash` solo si el módulo los declara; el resto, incluida la IP, en claro, sin cifrar el mensaje (ADR-026 §3.4). Prohibidos los triggers, los interceptores genéricos de MyBatis, la fila completa, el cuerpo de la petición y cualquier mapper fuera de M0 que mencione `ssg_audit`.
- **Verificar objetos existentes:** Antes de escribir un mapper, confirma que la tabla/vista/rutina existe consultando al usuario o el catálogo que entregue el DBA. Nunca asumas columnas; si no hay confirmación, genera `/solicitud-dba`.

## 2. Caché con Spring Data Redis + Spring Cache

- **Cuándo usar Redis (ADR-004):** Redis no es la opción por defecto. Úsalo solo si el caso cumple uno de estos cuatro supuestos; si no, la lectura va directa a PostgreSQL por MyBatis:
  1. **Lecturas calientes y catálogos estables:** tablas maestras, parámetros, configuraciones o consultas MyBatis muy repetidas, con TTL corto o medio.
  2. **Protección ante picos (*thundering herd* / *rate limiting*):** contadores por ventana, límites por cliente o IP, o bloqueos distribuidos cortos antes de tocar PostgreSQL.
  3. **Estado efímero y coordinación:** sesiones, tokens de ida y vuelta, deduplicación temporal o *pub/sub* ligero.
  4. **Precálculo o agregaciones rápidas:** rankings, *sorted sets* o vistas resumidas donde se tolera un ligero retraso respecto de PostgreSQL.
  - **Nunca en Redis:** el almacén de `Idempotency-Key` (tabla `idempotency_keys`, ADR-009), los eventos y tareas (outbox + RabbitMQ, ADR-010), el bloqueo de tareas programadas que no pueden repetirse (ShedLock JDBC, ADR-012), ni datos que una decisión de negocio deba leer exactos al momento (saldos, cuotas de postulación, estados de un agregado antes de escribirlo).
  - **Tokens hacia servicios externos** (FIRMA PERÚ, SIAF Web, Turnitin, agente de IA, `client_credentials` de Cognito): se guardan en la memoria de cada instancia hasta su vencimiento, no en Redis, porque son secretos. Cada instancia pide su propio token. El acceso concurrente se protege con `ReentrantLock` o una operación atómica, no con `synchronized` (Virtual Threads).
  - **Respuestas de M10 con datos personales** (RENIEC, SUNAT de personas, CTI Vitae, DINA, CV-DINA, RENACYT): no se guardan en Redis. El dato personal se guarda una sola vez en `Person` de M01 (único escritor). M10 solo guarda en caché datos no personales (tipo de cambio, listas de referencia, catálogos).
  - Al proponer una región de caché o una estructura de Redis, indica en el código o en la documentación del servicio cuál de los cuatro supuestos cumple.
- **Ubicación en adaptadores:** Coloca `@Cacheable`, `@CachePut` y `@CacheEvict` en los métodos del adaptador de salida en `*-infrastructure` (ej. `CachedContestRepositoryAdapter`), nunca en los puertos de `*-domain`.
- **Claves en inglés (`camelCase` / `kebab-case`):** Define nombres de caché y claves predecibles en inglés (ej. `value = "contests"`, `key = "#contestId.value()"`).
- **Serialización explícita:** Usa serialización JSON sobre records propios de `*-infrastructure` (`ContestCacheEntry`), nunca serialización binaria JDK (`Serializable`) sobre entidades del dominio.
- **TTL obligatorio y resiliencia:** Toda región de caché debe tener un TTL configurado en `*-bootstrap` (`spring.cache.redis.time-to-live`; `CacheConfig` falla al arrancar si falta). La degradación ante indisponibilidad de Redis ya está implementada en `CacheConfig.DegradedCacheErrorHandler` (`log.warn` + fallback a BD): reutilízalo, no crees otro `CacheErrorHandler`.
- **Privacidad (PII):** Nunca almacenes datos personales sensibles sin cifrar ni secretos en claves o valores de Redis.

## 3. Virtual Threads, Pools y Mamparos (Bulkheads)

- **Evitar bloqueo prolongado (Pinning):** Dentro de adaptadores ejecutados sobre Virtual Threads, evita bloques `synchronized` largos que involucren operaciones de E/S (red/BD); usa `ReentrantLock` si requieres exclusión mutua.
- **Protección de recursos externos:** Envuelve los clientes HTTP hacia microservicios externos en adaptadores con **mamparos (`@Bulkhead`)** y timeouts explícitos para que una dependencia lenta no agote los hilos o conexiones del servicio.
