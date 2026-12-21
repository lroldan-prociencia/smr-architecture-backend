# ADR-011: Relay del outbox por sondeo con `FOR UPDATE SKIP LOCKED`

- **Estado:** Aceptado
- **Ajustado por ADR-026 (16/12/2026):** el outbox también transporta las entradas de auditoría hacia `smr.<api>.audit`, publicadas con `mandatory` como las tareas (sin ruta = error de configuración).
- **Ajustado el 21/12/2026 (ADR-030 §5, punto 8):** estados del estándar del DBA. Un fallo pasa a `FAILED` y se reintenta; al agotar los intentos pasa a `DEAD` (antes `FAILED`). El sondeo toma `PENDING` y `FAILED`. El mismo relay atiende `outbox_events` y `audit_outbox`.
- **Fecha:** 2026-12-09
- **Contexto / Módulo afectado:** Todas las APIs de SMR que publican en RabbitMQ · `*-infrastructure` (`messaging/outbox/`, adaptador MyBatis) y `*-bootstrap` (planificación y configuración)
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

ADR-008 obliga a guardar los eventos en `outbox_events` dentro de la misma transacción local que el cambio de negocio. ADR-010 obliga a publicar en RabbitMQ solo desde esa tabla, con *publisher confirms*. Falta definir el **relay**: el proceso que lee el outbox, publica en el broker y marca cada registro como enviado.

Restricciones:

- Las APIs corren con **varias instancias**: dos instancias no deben publicar el mismo registro a la vez, y una instancia caída no puede dejar registros bloqueados para siempre.
- El usuario de base de datos solo tiene permisos DML (ADR-003). No puede crear triggers ni slots de replicación, ni administrar el esquema.
- Cada API es independiente y no hay librerías comunes: el relay se implementa en cada API siguiendo esta convención.
- La entrega es *al menos una vez* (ADR-010): un duplicado ocasional es aceptable porque el inbox del consumidor lo absorbe.

## 2. Opciones Evaluadas

1. **Sondeo periódico en cada instancia con `SELECT … FOR UPDATE SKIP LOCKED` (Elegida).**
   - Ventajas:
     - solo usa DML y PostgreSQL estándar;
     - todas las instancias trabajan en paralelo sin elegir líder ni usar un bloqueo distribuido, porque cada una toma un lote que las demás saltan;
     - si una instancia cae, su transacción se revierte y los registros vuelven a quedar disponibles.
   - Desventajas:
     - agrega una latencia de hasta un intervalo de sondeo;
     - consulta la tabla aunque no haya eventos;
     - retiene una conexión HikariCP mientras publica el lote.
2. **Captura de cambios (CDC) sobre el WAL de PostgreSQL, por ejemplo con Debezium.**
   - Ventajas: latencia mínima y sin sondeo.
   - Desventajas: requiere replicación lógica y un slot por API, que administra el DBA; suma un componente más que operar; el backend no controla los reintentos ni el marcado.
   - Descartada por costo operativo y por salir del gobierno DML del backend.
3. **`LISTEN/NOTIFY` de PostgreSQL.**
   - Requiere un trigger (DDL) o un `NOTIFY` dentro de cada transacción, más una conexión permanente fuera del pool.
   - Las notificaciones se pierden si nadie escucha, así que igual necesita sondeo de respaldo.
   - Descartada.
4. **Una sola instancia publicadora, con elección de líder o bloqueo distribuido (ShedLock o Quartz en clúster).**
   - Ventajas: simple de razonar.
   - Desventajas: no escala con las instancias; depende de un mecanismo de coordinación entre instancias; si el líder se demora, todo el outbox espera.
   - Descartada: `SKIP LOCKED` da la misma exclusión sin líder.
5. **Publicar directo tras el commit (`afterCommit`) y usar el sondeo solo como respaldo.**
   - Ventajas: menor latencia.
   - Desventajas: hay dos caminos de publicación que mantener y probar, y crecen los duplicados.
   - Descartada por ahora. Se puede reconsiderar si un flujo demuestra que necesita menos latencia que el intervalo de sondeo.

## 3. Decisión Tomada

Cada API publicadora ejecuta en **todas sus instancias** un relay por sondeo que toma lotes de `outbox_events` con `FOR UPDATE SKIP LOCKED`, publica en RabbitMQ con confirmaciones y actualiza cada registro en la misma transacción.

### 3.1 Qué transporta el outbox

El outbox transporta tanto los **eventos de integración** (`smr.<api>.events`) como el **trabajo interno** (`smr.<api>.tasks`) definidos en ADR-010. Por ejemplo, en M02 las tareas de recuperación de CV se crean en la misma transacción que la ficha, así que no se pierden si la API cae justo después del commit.

### 3.2 Contenido de cada registro

Especificación para el DBA, con nombres en inglés según ADR-006:

- **Identificación:**
  - `event_id`: clave primaria; es el `message_id` AMQP;
  - tipo e identificador del agregado;
  - `exchange` de destino y `routing_key`.
- **Contenido:**
  - `payload` JSON, solo con identificadores opacos y sin PII;
  - cabeceras a propagar: `correlation_id` y contexto de traza de OpenTelemetry.
- **Estado del envío:**
  - `status`: `PENDING`, `PUBLISHED`, `FAILED` (falló, se reintenta) o `DEAD` (agotó los reintentos);
  - número de intentos (`attempts`) y fecha del próximo intento (`next_attempt_at`);
  - último error técnico, resumido y sin PII.
- **Fechas:** `occurred_at` y `published_at`.
- **Índice parcial** sobre los registros `PENDING` y `FAILED` por fecha del próximo intento, para que el sondeo no recorra los ya publicados ni los `DEAD`.

### 3.3 Ciclo del relay

En cada ciclo, y dentro de **una transacción local**:

1. Toma un lote de registros `PENDING` o `FAILED` cuyo próximo intento ya venció, ordenados por `occurred_at`, con `FOR UPDATE SKIP LOCKED`. Las otras instancias saltan esas filas.
2. Publica cada mensaje con entrega persistente y las propiedades AMQP de ADR-010.
3. Espera las confirmaciones del broker con un **timeout acotado**.
4. Actualiza cada registro:
   - **confirmado (`ack`):** pasa a `PUBLISHED` y guarda `published_at`;
   - **rechazado (`nack`), sin confirmación a tiempo o devuelto sin ruta en el exchange de trabajo:** pasa a `FAILED`, suma un intento, guarda `last_error` y programa el siguiente con espera exponencial y jitter;
   - **intentos agotados:** pasa a `DEAD`, se registra un `log.error` con el `event_id` y se dispara una alerta.
5. Confirma la transacción y libera los bloqueos.

**Fallo a mitad de lote:** si la instancia cae después de publicar y antes del commit, la transacción se revierte y los registros vuelven a `PENDING`. Se publicarán de nuevo, y el inbox del consumidor descarta el duplicado. Es la entrega *al menos una vez* asumida en ADR-010.

**Mensajes sin ruta:**

- **Exchange de eventos (`smr.<api>.events`):** se publica **sin `mandatory`**. Que todavía no haya suscriptores es válido en Pub/Sub, y el evento se marca `PUBLISHED`.
- **Exchange de trabajo (`smr.<api>.tasks`):** se publica **con `mandatory`**. Un mensaje sin ruta indica un error de configuración de la propia API y se trata como fallo.

Esto precisa la regla de ADR-010 §3.4.

### 3.4 Parámetros

Se configuran con `@ConfigurationProperties` validados (`@Validated`). Los valores iniciales se ajustan por API.

| Parámetro | Valor inicial | Nota |
| :-------- | :------------ | :--- |
| Intervalo de sondeo | 1 s | Fija la latencia máxima añadida |
| Tamaño de lote | 100 | Acota cuánto tiempo se retienen bloqueos y conexión |
| Timeout de confirmación | 5 s | Por lote |
| Intentos máximos | 10 | Con espera exponencial y jitter |
| Relay habilitado | `true` | Permite desactivarlo por instancia sin desplegar |

### 3.5 Orden

No se garantiza el orden global:

- los lotes se reparten entre instancias;
- un reintento puede adelantar a un evento posterior.

Dentro de un mismo lote se respeta `occurred_at`. Un consumidor que necesite orden por agregado debe usar la `version` del agregado (ADR-010 §4), descartando o postergando lo que llegue desfasado.

### 3.6 Ubicación en la arquitectura hexagonal

- **`*-domain` y `*-application`:** solo conocen el puerto para registrar eventos y tareas (ADR-010 §3.6). No saben que existe un relay.
- **`*-infrastructure/messaging/outbox/`:**
  - mapper MyBatis del outbox (solo DML, `#{...}`, `<resultMap>`);
  - el relay con `@Transactional`;
  - la publicación con `RabbitTemplate`.
- **`*-bootstrap`:**
  - habilita la planificación;
  - registra el relay;
  - reserva conexiones en HikariCP para el relay;
  - lo detiene de forma ordenada al apagar: no toma lotes nuevos y termina el lote en curso.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - ningún evento ni tarea confirmados en base se pierde, aunque caigan la API o el broker;
  - escala con las instancias sin líder ni bloqueo distribuido;
  - todo se resuelve con DML, dentro del gobierno de ADR-003.
- **Riesgos / Compensaciones:**
  - cada API debe pedir al DBA su tabla `outbox_events` y el índice parcial con `/solicitud-dba`;
  - el relay ocupa conexiones del pool mientras publica: el tamaño de lote y el timeout de confirmación deben mantener corta la transacción, y el pool HikariCP debe dimensionarse contando al relay;
  - si el broker no está disponible, el outbox crece. Se necesitan métricas de registros `PENDING` y `FAILED`, antigüedad del pendiente más viejo y registros `DEAD`, con alertas;
  - los registros `DEAD` se reprocesan con un procedimiento operativo que los devuelve a `PENDING`;
  - el relay no borra registros; la retención de `PUBLISHED` la define ADR-014.
- **Efecto en otras decisiones:**
  - el relay no necesita coordinación entre instancias;
  - las demás tareas periódicas, como la limpieza de `idempotency_keys` (ADR-009), siguen ADR-012.
- **Verificación:**
  - **Pruebas del relay:** una por regla.
    - Un `ack` marca `PUBLISHED`.
    - Un `nack` pasa a `FAILED`, suma un intento y reprograma.
    - Un `FAILED` vencido vuelve a tomarse en el siguiente sondeo.
    - Al agotar los intentos el registro pasa a `DEAD`.
    - Un mensaje de trabajo sin ruta cuenta como fallo.
    - Un evento sin suscriptores se marca `PUBLISHED`.
  - **Pruebas de integración con PostgreSQL y RabbitMQ reales:**
    - dos relays concurrentes no publican el mismo registro;
    - una caída antes del commit deja el registro en `PENDING`;
    - un evento confirmado en el outbox llega al exchange.
  - **ArchUnit:** el relay y `RabbitTemplate` viven solo en `*-infrastructure`.
  - **Regla:** `.claude/rules/patrones-distribuidos-datos.md` (§3) apunta a este ADR.
