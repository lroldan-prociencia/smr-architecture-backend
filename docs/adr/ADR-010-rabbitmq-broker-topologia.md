# ADR-010: RabbitMQ como broker de mensajería, con topología y convención de nombres

- **Estado:** Aceptado
- **Ajustado por ADR-026 (16/12/2026):** excepción acotada para la auditoría. Cada API declara además un exchange `direct` `smr.<api>.audit` que solo lleva mensajes `audit-entry.v1` hacia la cola `smr.audit-monitoring.audit-entries` de M0; solo el usuario de RabbitMQ de M0 puede enlazar colas a esos exchanges.
- **Fecha:** 2026-12-09
- **Contexto / Módulo afectado:** Todas las APIs de SMR que publican o consumen eventos · `*-infrastructure` (adaptadores `messaging/`) y `*-bootstrap` (declaración de recursos AMQP)
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

ADR-008 exige el Transactional Outbox en los productores, el Inbox en los consumidores y reintentos acotados con Dead Letter Queue (DLQ), pero dejó pendiente el broker. Sin un broker y una topología acordados, cada API nombraría y declararía colas a su manera.

El legado SmartSIG ya usa RabbitMQ, pero con estos problemas:

- No tiene outbox: un cambio de negocio puede confirmarse sin que su evento se publique, o al revés.
- No tiene inbox: un mensaje que llega dos veces se procesa dos veces.
- Las colas no son durables ni tienen DLQ.
- Ante un fallo parcial, un JOB reintenta el proceso completo. Por ejemplo, si falla un CV de 12 integrantes, se piden los 12 otra vez.

En SMR, el primer caso es M02: recuperar los CV-DINA de cada integrante (vía M10, `external-integrations`) y generar el PDF de la ficha con colas durables separadas, reintentando solo lo que falló.

Restricciones:

- Cada API administra su propio esquema y no hay librerías comunes entre APIs. Las convenciones se fijan aquí y cada API las aplica por su cuenta.
- La infraestructura se queda en RabbitMQ: no se usan servicios gestionados de AWS.
- `*-domain` y `*-application` no conocen el broker (ADR-001).
- Credenciales externalizadas (ADR-007) y nombres técnicos en inglés (ADR-006).

## 2. Opciones Evaluadas

1. **RabbitMQ (Elegida).**
   - Ventajas: el equipo ya lo opera; Spring AMQP tiene soporte nativo; resuelve colas de trabajo y Pub/Sub con exchanges; trae dead-lettering, TTL, confirmaciones del publicador y colas quorum replicadas.
   - Desventajas: no conserva un historial de eventos para volver a leerlo; reprocesar depende de las DLQ y de las tablas `outbox_events`.
2. **Apache Kafka.**
   - Ventajas: guarda los eventos como un registro que se puede volver a leer y escala a altos volúmenes.
   - Desventajas: cuesta más operarlo; los reintentos con espera y las DLQ hay que construirlos aparte; el volumen de SMR (picos por cierre de convocatoria) no lo justifica.
3. **Amazon SQS/SNS.** Descartada porque SMR no usa servicios gestionados de AWS.
4. **Redis Streams.** Descartada porque Redis es una caché prescindible con degradación elegante (ADR-004) y no puede ser el transporte confiable de eventos.

Dentro de RabbitMQ se evaluó además cómo agrupar los exchanges de eventos. En las tres variantes el enrutamiento es el mismo: exchange `topic`, una cola propia por consumidor y bindings por patrón de routing key.

1. **Un exchange por API productora, `smr.<api>.events` (Elegida).**
   - Ventajas:
     - la API que publica es dueña de su exchange, igual que de su esquema;
     - el permiso del usuario de RabbitMQ (`^smr\.<api>\..*`) hace que el broker impida a una API publicar en un exchange ajeno;
     - las routing keys de productores distintos no pueden chocar;
     - las métricas se separan por productor, y retirar una API es borrar su exchange;
     - cada API declara su exchange al arrancar, sin depender de un recurso común.
   - Desventajas: el consumidor necesita un binding por cada productor que escucha; hay un exchange por API productora (unos diez).
2. **Un exchange compartido por todo SMR, `smr.events`.**
   - Ventajas: un solo recurso, y cada consumidor se enlaza siempre al mismo exchange.
   - Desventajas:
     - todas las APIs necesitan permiso de escritura sobre él, así que el broker no impide que una API publique eventos que no le corresponden, y solo la convención lo evita;
     - dos APIs pueden usar la misma routing key sin querer y mezclar eventos en sus consumidores;
     - nadie es dueño del exchange: alguien tiene que crearlo, o todas las APIs deben declararlo con argumentos idénticos (si no, la declaración falla);
     - retirar un productor exige revisar bindings ajenos.
   - Descartada porque reintroduce un recurso compartido y deja la garantía de autoría en manos de la disciplina de cada equipo.
3. **Un exchange por grupo funcional, `smr.m01.events`.**
   - Descartada: si un grupo termina con varias APIs, estas compartirían exchange y permisos, y dentro del grupo se perdería la garantía de quién publica.

## 3. Decisión Tomada

RabbitMQ es el broker de mensajería de SMR para eventos de integración, colas de trabajo, reintentos y DLQ.

### 3.1 Propiedad de los recursos

- **Un exchange de eventos por API productora**, nunca uno compartido ni uno por grupo funcional. Si un grupo (por ejemplo M01) se divide en varias APIs, cada una tiene su propio exchange.
- **El productor** declara solo su exchange de eventos. No conoce a sus consumidores.
- **El consumidor** declara sus colas, sus colas de reintento y DLQ, y los bindings hacia el exchange del productor.
- Cada API declara sus recursos al arrancar con Spring AMQP en `*-bootstrap/config/` (todos durables). No se crean recursos a mano en el broker.
- Una API nunca consume la cola de otra API.

### 3.2 Convención de nombres

Todos los nombres van en inglés, en minúsculas, separados por puntos, con `kebab-case` dentro de cada segmento. `<api>` es el nombre técnico de la API dueña del recurso, por ejemplo `contest-submission-evaluation` (M02) o `platform-security` (M01).

| Recurso | Formato | Ejemplo |
| :------ | :------ | :------ |
| Virtual host | `smr` | `smr` |
| Exchange de eventos (tipo `topic`) | `smr.<api>.events` | `smr.contest-submission-evaluation.events` |
| Routing key de evento | `<aggregate>.<event-in-past-tense>.v<N>` | `contest.published.v1`, `submission.submitted.v1` |
| Cola de un consumidor de eventos | `smr.<consumer-api>.<purpose>` | `smr.notification.submission-submitted` |
| Exchange de trabajo interno (tipo `direct`) | `smr.<api>.tasks` | `smr.contest-submission-evaluation.tasks` |
| Cola de trabajo interno | `smr.<api>.<task>` | `smr.contest-submission-evaluation.member-cv-retrieval`, `smr.contest-submission-evaluation.pdf-generation` |
| Cola de reintento | `<queue>.retry` | `smr.contest-submission-evaluation.member-cv-retrieval.retry` |
| Dead Letter Queue | `<queue>.dlq` | `smr.contest-submission-evaluation.member-cv-retrieval.dlq` |
| Exchange de dead-letter (tipo `direct`) | `smr.<api>.dlx` | `smr.contest-submission-evaluation.dlx` |

- **Eventos de integración:** hechos ya ocurridos que otras APIs pueden escuchar. Se publican en `smr.<api>.events`, siempre desde el outbox.
- **Trabajo interno:** tareas que una API se encarga a sí misma para dividir un proceso largo. Por ejemplo, un mensaje por integrante para su CV, en lugar de un JOB que reintenta la ficha completa. Van por `smr.<api>.tasks` y nunca se exponen a otras APIs.
- El sufijo `v<N>` de la routing key cambia solo con cambios incompatibles del evento. La política de versionado y su documentación (AsyncAPI) se definen en ADR-013.

### 3.3 Tipo de cola

- Las colas de negocio, de reintento y DLQ son **quorum queues** (durables y replicadas).
- No se usan colas clásicas no durables, exclusivas ni con borrado automático para negocio.
- Cada cola de negocio fija un `x-delivery-limit` como red de seguridad ante caídas repetidas del consumidor. Al superarlo, el mensaje pasa a su DLQ.

### 3.4 Publicación

- Los eventos de integración se publican **solo desde `outbox_events`** (ADR-008), nunca directamente dentro del caso de uso.
- El mecanismo del relay del outbox (sondeo, frecuencia, varias instancias) se define en ADR-011.
- Cada mensaje se publica:
  - con entrega persistente (`delivery_mode = 2`);
  - con confirmaciones del publicador (*publisher confirms*);
  - con `mandatory` solo en el exchange de trabajo (`smr.<api>.tasks`), donde un mensaje sin ruta es un error de configuración. En el exchange de eventos no se usa, porque un evento sin suscriptores es válido (ADR-011 §3.3).
- El registro del outbox se marca como enviado solo después de la confirmación del broker. Un mensaje sin confirmar se vuelve a enviar, y el inbox del consumidor absorbe el duplicado.
- **Propiedades AMQP de cada mensaje:**
  - `message_id` = `eventId`;
  - `correlation_id` = `X-Correlation-Id` de la operación de origen;
  - `type` = routing key;
  - `content_type` = `application/json`;
  - `timestamp` = `occurredAt`;
  - cabeceras de traza de OpenTelemetry.
- **Cuerpo:** JSON con los metadatos estándar (`eventId`, `occurredAt`, `correlationId`, `aggregateId`) y solo identificadores opacos. No viajan datos personales (PII) ni secretos en el cuerpo, las cabeceras ni las routing keys.

### 3.5 Consumo, reintentos y DLQ

- **Acuse manual:** el consumidor confirma (`ack`) el mensaje solo después de que se confirma su transacción local, que registra el `eventId` en `inbox_events` y aplica el cambio de negocio.
  - Si el `eventId` ya está en el inbox, el mensaje se confirma sin volver a ejecutar efectos.
- **Prefetch acotado** por cola y alineado con el bulkhead y el pool HikariCP de la API (ADR-002). Nunca se deja ilimitado.
- **Fallo transitorio** (timeout, `503`, circuito abierto):
  - el mensaje se rechaza sin reencolar y pasa a `<queue>.retry`;
  - `<queue>.retry` tiene un TTL de espera y devuelve el mensaje a la cola original al vencer;
  - el número de intentos se cuenta con la cabecera `x-death`.
- **Espera creciente:** los flujos que la necesiten pueden usar varios niveles (`<queue>.retry.1`, `<queue>.retry.2`, …) con TTL crecientes.
- **Intentos máximos y TTL** se configuran por cola con `@ConfigurationProperties` validados.
- **Fallo permanente o intentos agotados:**
  - se aplica a errores de negocio, mensajes inválidos o respuestas definitivas como «investigador no encontrado»;
  - el mensaje va a `<queue>.dlq` sin más reintentos.
- **Reproceso:** las DLQ no tienen consumidor automático. Generan alerta y se reprocesan con un procedimiento operativo explícito, que vuelve a pasar por el inbox.
- Los reintentos dentro del mismo hilo del consumidor (`RetryTemplate` en memoria) se limitan a reintentos cortos de pocos segundos. Las esperas largas usan la cola de reintento, para no bloquear el consumidor.

### 3.6 Ubicación en la arquitectura hexagonal

- **`*-domain`:**
  - eventos de dominio (`record`);
  - puerto de salida para registrar eventos en el outbox;
  - puertos para encargar trabajo asíncrono.
- **`*-application`:**
  - genera los eventos y los entrega al puerto, sin Spring ni tipos AMQP;
  - los casos de uso que procesan mensajes reciben comandos propios.
- **`*-infrastructure/messaging/`:**
  - adaptador del outbox (MyBatis);
  - relay publicador (`RabbitTemplate`);
  - listeners `@RabbitListener`, que actúan como capa anti-corrupción: traducen el mensaje a un comando, registran el inbox y llaman al caso de uso.
- **`*-bootstrap/config/`:**
  - declaración de exchanges, colas, bindings, DLX y DLQ;
  - conexión, confirmaciones y prefetch.

### 3.7 Seguridad y operación

- Hay un vhost `smr` y un usuario de RabbitMQ por API. Sus permisos `configure`, `write` y `read` se limitan por expresión regular a sus propios recursos (`^smr\.<api>\..*`), más lectura de los exchanges que consume.
- Conexión con TLS. Las credenciales van en `backend-config/*.properties` o variables de entorno (ADR-007).
- Al consumir, la API actúa con su propia identidad de servicio. El mensaje no transporta el token del usuario de origen.
- El listener copia `correlation_id` al MDC (`X-Correlation-Id`) y continúa la traza de OpenTelemetry.
- Hay métricas de profundidad de colas y alerta cuando una DLQ tiene mensajes.
- El listener se detiene de forma ordenada en el apagado (*graceful shutdown*), sin perder mensajes sin confirmar.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - un cambio de negocio confirmado siempre termina publicando su evento (outbox), y un evento repetido no duplica efectos (inbox);
  - los fallos parciales se reintentan por unidad (un CV) y no por proceso completo (la ficha);
  - todas las APIs comparten nombres y comportamiento sin compartir código.
- **Riesgos / Compensaciones:**
  - las quorum queues requieren un clúster RabbitMQ de al menos tres nodos en producción;
  - cada API debe pedir al DBA sus tablas `outbox_events` e `inbox_events` con `/solicitud-dba`;
  - las DLQ necesitan un responsable operativo y un procedimiento de reproceso;
  - la entrega es *al menos una vez*: todo consumidor debe ser idempotente mediante el inbox;
  - no hay orden global garantizado entre mensajes: si un flujo necesita orden, debe resolverlo con la `version` del agregado.
- **Decisiones relacionadas:** relay del outbox (ADR-011), contratos de eventos (ADR-013) y retención de `inbox_events` y `outbox_events` (ADR-014).
- **Verificación:**
  - **ArchUnit:** `*-domain` y `*-application` no dependen de `org.springframework.amqp` ni de `com.rabbitmq`.
  - **Pruebas de integración con un RabbitMQ real:**
    - un evento confirmado en el outbox llega al exchange;
    - un mensaje duplicado se procesa una sola vez;
    - un fallo transitorio pasa por `.retry` y vuelve;
    - al agotar los intentos el mensaje termina en `.dlq`.
  - **Pruebas del listener:** una por regla (ack tras commit, duplicado descartado, fallo permanente a DLQ).
  - **Regla:** `.claude/rules/patrones-distribuidos-datos.md` (§2) apunta a este ADR.
