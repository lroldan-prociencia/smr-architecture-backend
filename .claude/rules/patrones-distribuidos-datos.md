---
paths:
  - "**/*-application/**"
  - "**/*-infrastructure/**"
  - "**/*-api/**"
---

# Patrones de Comunicación, Datos y Consistencia Distribuida

## 1. Estructura y Evolución (BFF / Strangler Fig / BD por Servicio)

- **Base de datos por servicio:** Prohibido compartir esquemas o tablas directamente con otros microservicios; toda integración de datos se realiza vía API con contrato o eventos.
- **Patrón BFF / Strangler Fig:** Si el servicio actúa como BFF o fachada de migración (_Strangler Fig_), mantiene la orquestación de llamadas en `*-application` y adapta los modelos heredados exclusivamente en `*-infrastructure`, sin contaminar `*-domain`.

## 2. Comunicación Síncrona y Asíncrona

- **Síncrona con contrato:** Toda llamada REST saliente debe usar clientes tipados con timeouts y contratos explícitos.
- **Asíncrona por eventos (Pub/Sub y Colas):**
  - **Broker RabbitMQ (ADR-010):** El productor declara solo su exchange `smr.<api>.events` y publica desde `outbox_events` con *publisher confirms*. El consumidor declara sus colas quorum `smr.<api>.<purpose>` con `.retry` (TTL) y `.dlq`, confirma (`ack`) tras el commit del inbox y nunca consume colas de otra API. Recursos declarados en `*-bootstrap`; listeners en `*-infrastructure/messaging/`; sin tipos AMQP en `*-domain`/`*-application`; sin PII en mensajes.
  - Publica eventos de integración inmutables (`record`) con el sobre estándar de ADR-013 (`eventId`, `eventType`, `eventVersion`, `occurredAt`, `producer`, `correlationId`, `aggregateType`, `aggregateId`, `aggregateVersion`, `data`).
  - **Contrato de eventos (ADR-013):** El productor documenta sus eventos en `*-api/src/main/resources/asyncapi/<api>-events.yaml` (AsyncAPI 3.0). El evento de dominio (`*-domain/event/`) se traduce al DTO de integración en `*-infrastructure/messaging/`. Cambio compatible (campo opcional, valor de enumeración, evento nuevo) mantiene `vN`; incompatible publica `vN+1` en paralelo hasta retirar `vN`. El consumidor usa su propio DTO, ignora campos desconocidos y nunca importa clases del productor.
  - Configura colas de consumidores con **reintentos acotados y Dead Letter Queue (DLQ)** para mensajes envenenados.
  - **Sagas y BPM (ADR-021):** coreografía solo para avisar (reacciones desacopladas sin orden obligatorio). Un flujo de varios pasos con orden obligatorio es una **saga con estado explícito** en el agregado del módulo dueño, orquestada en `*-application` (estados persistidos, tareas por outbox, resultados por inbox); las secuencias con SIAF las lleva M06. Las tareas humanas (aprobar, observar, verificar, autorizar) las modela M08, que llama a los comandos REST del módulo con `Idempotency-Key` = instancia + actividad y el actor; el módulo nunca depende del motor ni M08 escribe datos ajenos. El proceso nace de un evento del outbox, nunca de una llamada después del `commit`. Sin compensación automática en SIAF: el rechazo o la anulación los decide una persona.

## 3. Consistencia, Idempotencia y Concurrencia en Datos

- **Idempotencia obligatoria:** Todo endpoint de creación/mutación crítica (`POST`/`PATCH`) y todo consumidor de eventos (**Inbox Pattern**) debe verificar una clave única (`Idempotency-Key` o `eventId`) antes de ejecutar efectos secundarios.
- **Transactional Outbox:** Cuando una operación modifique estado en BD y deba publicar un evento, persiste el evento en una tabla `outbox_events` dentro de la **misma transacción local** de MyBatis. Como `*-application` no usa Spring, la transacción se abre en el adaptador de `*-infrastructure` (método `@Transactional` que guarda agregado + evento) o en un decorador del caso de uso en `*-bootstrap` con `TransactionTemplate` (ver `dominio-aplicacion.md`). La tabla `outbox_events` la crea el DBA (`/solicitud-dba`). El relay (ADR-011) corre en todas las instancias, toma lotes `PENDING` y `FAILED` vencidos de `outbox_events` y `audit_outbox` con `FOR UPDATE SKIP LOCKED`, publica con *publisher confirms* y marca `PUBLISHED`; un fallo pasa a `FAILED` con reintento por backoff + jitter y, al agotar los intentos, a `DEAD` con alarma (estados del DBA, ADR-030), en la misma transacción; no borra registros. **Retención (ADR-014):** limpieza diaria en lotes con `SKIP LOCKED` (tarea nivel 1, ADR-012): `outbox_events` y `audit_outbox` en `PUBLISHED` 7 días, `PENDING`/`FAILED`/`DEAD` nunca; `inbox_events` en `PROCESSED` 30 días (`RECEIVED`/`FAILED` nunca), sin cuerpo del mensaje, y siempre mayor que la ventana de reproceso de DLQ. Eventos sin `mandatory`; tareas (`smr.<api>.tasks`) con `mandatory`.
- **Almacén de idempotencia (ADR-009):** Tabla `idempotency_keys` en el esquema propio de cada API, registrada en la misma transacción local que el cambio de negocio (solicítala al DBA con `/solicitud-dba`). Repetición completada → respuesta guardada; en curso → `409`; misma clave con otro contenido → `422`. Redis no se usa como almacén de idempotencia. Los consumidores de eventos siguen usando `inbox_events`.
  - **Operaciones que exigen `Idempotency-Key`** (escrituras con efecto real que el frontend o el BPM pueden repetir: dinero, envíos, correos o costo):
    - **M01:** pedir el envío de `Notification`.
    - **M11:** crear `SignatureRequest`, pedir el espacio de subida de una `DocumentVersion`.
    - **M02:** crear y enviar `Submission`, enviar `Evaluation`, registrar `ConflictOfInterestDeclaration`, enviar `PanelistReview`, registrar `FundingDecision`, enviar `EvaluatorInvitation`, pedir `SimilarityCheck` (consume créditos de Turnitin), generar `EvaluatorPaymentList`.
    - **M03:** `DisbursementRequest` (individual y masiva), crear `GrantAgreement`, registrar `ExpenseReceipt` y `Refund`, enviar informes (ITF, IFR, ITAP, ITC) y pedir el análisis IA de vinculación (pendiente de reunión).
    - **M04:** registrar `BalanceReduction` y `ReconciliationMinutes`.
    - **M05:** enviar y aprobar `BudgetModificationNote`, pedir a mano la sincronización de metas o de clasificadores.
    - **M06:** CCP, compromiso anual, compromiso mensual, devengado y giro.
    - **M08:** completar una tarea humana (aprobar u observar) e iniciar un proceso.
  - **No la necesitan:** `GET`; `PUT` que reemplaza el recurso completo; cambios protegidos con `version` (el bloqueo optimista ya devuelve `409`); consumidores de mensajes, incluidas las tareas de M07 hacia SIAF (`inbox_events`, y M07 además controla duplicados por la clave del expediente); callbacks de FIRMA PERÚ (tokens de un solo uso, ADR-018). SmartSIG no tiene claves de idempotencia: solo valida el estado y usa un `UPDATE` condicional en la cuota de postulaciones.
- **Bloqueo optimista (Optimistic Locking):** Los agregados mutables tienen la columna `row_version` (estándar del DBA, ADR-030; en dominio y API se llama `version`) y los `UPDATE` de MyBatis validan `WHERE id = #{id} AND row_version = #{rowVersion}` en los `UPDATE` de MyBatis, lanzando una excepción de conflicto (`409 Conflict` en `ProblemDetail`) si `rowsAffected == 0`.
- **CQRS y Read Models:** Separa comandos de escritura (que pasan por el agregado de dominio) de consultas complejas de lectura (que pueden consultar proyecciones optimizadas `ReadModel` o caché Redis directamente desde `*-infrastructure`, solo si cumple uno de los supuestos de ADR-004).
