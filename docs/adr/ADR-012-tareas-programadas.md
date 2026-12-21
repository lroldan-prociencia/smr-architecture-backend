# ADR-012: Reprogramación de los JOBs del legado y tareas programadas en dos niveles

- **Estado:** Aceptado
- **Fecha:** 2026-12-09
- **Contexto / Módulo afectado:** Todas las APIs de SMR con tareas periódicas · `*-infrastructure` (`scheduling/`), `*-application` (casos de uso) y `*-bootstrap` (planificación y configuración)
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

SmartSIG tiene 28 clases de JOBs Quartz en clúster, sobre las tablas `qrtz_*`, con 25 hilos y 23 calendarios registrados en la base. Ese modelo describe el estado actual, no un requisito. En SMR los JOBs se **reprograman** para ajustarse al estándar en lugar de migrarse tal cual.

Muchos de esos JOBs compensan carencias que SMR ya resuelve con otras decisiones:

- 13 son alertas o avisos por correo, que pueden ser eventos.
- Uno verifica si la ficha quedó completa y, si no, reintenta el proceso entero.
- Otros lanzan integraciones (SIAF, SUNAT, RENIEC) que pueden dispararse por evento o tarea.

Restricciones:

- Las APIs corren con **varias instancias**: una tarea periódica no debe producir efectos duplicados, y la caída de una instancia no debe dejarla detenida.
- El usuario de base de datos solo tiene permisos DML (ADR-003). Cualquier tabla de soporte la crea el DBA.
- No hay librerías comunes: cada API aplica esta convención por su cuenta.
- `*-application` no usa Spring (ADR-001): la planificación es un adaptador.

## 2. Opciones Evaluadas

1. **Dos niveles: tareas que pueden correr en todas las instancias como regla, y ShedLock solo para las que no se pueden repetir (Elegida).**
   - Ventajas:
     - la mayoría de las tareas no necesita coordinación ni tablas extra, solo DML;
     - ShedLock es liviano (una tabla) y se usa únicamente donde hace falta;
     - si una instancia cae, otra retoma el trabajo en el siguiente ciclo.
   - Desventajas: obliga a diseñar cada tarea como idempotente; ShedLock no garantiza una ejecución única absoluta.
2. **Quartz en clúster.**
   - Ventajas: horarios persistentes y editables en tiempo de ejecución; manejo de ejecuciones perdidas (*misfire*).
   - Desventajas:
     - necesita unas 11 tablas `qrtz_*` en cada esquema y su propio pool de hilos;
     - repite el modelo del legado que se está rediseñando;
     - su ventaja solo importa si los horarios se cambian sin desplegar.
   - Descartada mientras no exista esa necesidad.
3. **Solo ShedLock para todas las tareas.**
   - Descartada: obliga a crear la tabla de bloqueos aunque la tarea no la necesite, y concentra en una instancia trabajo que todas pueden repartirse.
4. **Bloqueos *advisory* de PostgreSQL (`pg_try_advisory_lock`).**
   - Ventajas: no requiere tablas.
   - Desventajas: los identificadores son numéricos y globales a la base, así que dos APIs pueden chocar si comparten la base; además no dejan rastro visible de qué tarea corrió.
   - Descartada.
5. **Planificador externo (por ejemplo un CronJob del orquestador) que invoca un endpoint.**
   - Descartada: depende de una infraestructura no definida y obliga a exponer y proteger endpoints internos solo para disparar tareas.

## 3. Decisión Tomada

### 3.1 Reprogramación de los JOBs del legado

Cada JOB de SmartSIG se clasifica antes de pasarlo a SMR. Solo los de la última fila siguen siendo tareas programadas.

| Qué hace el JOB hoy | Cómo queda en SMR |
| :------------------ | :----------------- |
| Verificar y reintentar un proceso completo (por ejemplo, la ficha que quedó sin un CV) | Desaparece. Cada unidad de trabajo es una tarea en `smr.<api>.tasks`, con su reintento y su DLQ (ADR-010 y ADR-011) |
| Alertas y avisos por correo | Eventos publicados desde el outbox, que consume la API de notificaciones |
| Integraciones lanzadas por un JOB (envío a SIAF, consultas a SUNAT o RENIEC) | Las dispara un evento o una tarea, con idempotencia (ADR-009) y Resilience4j |
| Trabajo que realmente depende del reloj (cerrar convocatorias, detectar cierres próximos, tipo de cambio diario de la SBS, limpieza de tablas técnicas) | Tarea programada según §3.2 |

### 3.2 Mecanismo en dos niveles

**Nivel 1 (regla por defecto): la tarea corre en todas las instancias.**

Se usa para toda tarea que procese "filas que ya vencieron". La lanza un `@Scheduled` en cada instancia y cada ejecución reclama su trabajo en la base:

- con una actualización con condición, que solo afecta filas todavía en el estado de origen;
- o tomando lotes con `FOR UPDATE SKIP LOCKED`, como el relay del outbox (ADR-011).

Si dos instancias coinciden, la segunda no encuentra filas. Ejemplos:

- **Cerrar convocatorias:** se pasan a cerrado las abiertas cuya fecha de cierre ya pasó.
- **Detectar cierres próximos:** se marcan las convocatorias que aún no tienen aviso y se escribe un evento en el outbox en la misma transacción. La API de notificaciones envía el correo.
- **Limpiar `idempotency_keys`, `inbox_events` y `outbox_events`:** se borra en lotes con `SKIP LOCKED`, según la retención de cada tabla.

**Nivel 2 (excepción): `@Scheduled` + ShedLock con JDBC.**

Se usa solo para tareas sin filas pendientes que reclamar y cuya repetición tiene costo, típicamente una llamada externa, como obtener el tipo de cambio diario de la SBS. La tarea vive en la API dueña del dato, que guarda el resultado en su esquema y lo obtiene a través de `external-integrations` (M10), que no tiene base de datos.

- Cada API usa una tabla `shedlock` en su propio esquema, que se pide al DBA con `/solicitud-dba`.
- Se configura con la hora de la base (`usingDbTime()`), para no depender del reloj de cada instancia.
- Cada tarea fija:
  - `lockAtMostFor`: libera el bloqueo si la instancia cae;
  - `lockAtLeastFor`: evita que otra instancia repita la tarea en el mismo ciclo.
- El resultado se guarda igual de forma idempotente (por ejemplo, un tipo de cambio por fecha), porque ShedLock reduce las ejecuciones dobles pero no las elimina en todos los casos.

### 3.3 Reglas comunes

- **Horarios:** son expresiones cron fijas en `@ConfigurationProperties` validados, una por tarea. No se guardan calendarios en la base. Quartz se reconsidera con un ADR nuevo solo si el negocio necesita cambiar horarios sin desplegar.
- **Activación por instancia:** cada tarea tiene una propiedad que la activa o desactiva por instancia sin desplegar.
- **Lotes acotados:** cada ejecución procesa lotes acotados en transacciones cortas, para no retener conexiones de HikariCP.
- **Apagado ordenado:** la tarea no toma lotes nuevos y termina el que tiene en curso.
- **Observabilidad:**
  - cada ejecución registra un `log.info` con el nombre de la tarea y las filas procesadas, sin PII;
  - genera métricas de duración, filas procesadas y fallos;
  - los fallos se registran con `log.error` y generan una alerta.
- **Sin reintento del proceso completo:** si una parte falla, se reintenta esa unidad por cola (ADR-010).

### 3.4 Ubicación en la arquitectura hexagonal

- **`*-infrastructure/scheduling/`:** adaptador primario con `@Scheduled` (y `@SchedulerLock` en el nivel 2). Solo invoca el caso de uso; no contiene lógica de negocio.
- **`*-application`:** el caso de uso de la tarea, sin Spring. Por ejemplo, cerrar las convocatorias vencidas.
- **`*-infrastructure` (persistencia):** mappers MyBatis con la actualización con condición o la toma de lotes con `SKIP LOCKED`, y `@Transactional`.
- **`*-bootstrap`:**
  - habilita la planificación y ShedLock;
  - define el pool de hilos de planificación;
  - registra las propiedades de cada tarea.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - desaparecen los JOBs que reintentan procesos completos y los JOBs de alerta;
  - la mayoría de las tareas escala con las instancias sin coordinación;
  - no se necesitan las tablas `qrtz_*` ni el pool de 25 hilos.
- **Riesgos / Compensaciones:**
  - cada tarea debe diseñarse como idempotente; una tarea de nivel 1 mal escrita (sin condición ni `SKIP LOCKED`) duplicaría efectos;
  - las APIs con tareas de nivel 2 deben pedir su tabla `shedlock` al DBA;
  - una tarea que no corre por una caída se recupera en el siguiente ciclo; no hay recuperación de ejecuciones perdidas como en Quartz, así que el horario debe tolerar un ciclo perdido;
  - la clasificación de los 28 JOBs del legado debe hacerse JOB por JOB al reprogramar cada grupo.
- **Verificación:**
  - **Pruebas del caso de uso de cada tarea:** una por regla (procesa lo vencido, ignora lo no vencido, no duplica efectos al ejecutarse dos veces).
  - **Prueba de integración con PostgreSQL real:** dos ejecuciones concurrentes de una tarea de nivel 1 producen un solo efecto por fila.
  - **ArchUnit:**
    - `@Scheduled` y `@SchedulerLock` solo aparecen en `*-infrastructure`;
    - `*-application` no depende de `org.springframework.scheduling` ni de `net.javacrumbs.shedlock`.
  - **Regla:** `.claude/rules/resiliencia-seguridad-operacion.md` (§3) apunta a este ADR.
