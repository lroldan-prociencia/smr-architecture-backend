# Changelog

Formato [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y [SemVer](https://semver.org/lang/es/). Un cambio incompatible de contrato se marca `### ⚠ Incompatible` e implica subir la versión mayor.

## [Unreleased]

### Added

- CRUD de ítems de catálogo `CatalogItem` sobre la tabla heredada `lista`: endpoints `/v1/catalog-items` (`listCatalogItems` paginado con filtros `catalogType`/`status`, `createCatalogItem` con 201 + `Location`, `getCatalogItem`, `updateCatalogItem`, `deactivateCatalogItem` como eliminación lógica idempotente con 204), autorización por scopes `catalog-items:read` / `catalog-items:write`, dominio (`CatalogItem`, `CatalogItemRepository`, excepciones 404/409/422), `CatalogItemService`, `CatalogItemPersistenceAdapter` con MyBatis y pruebas (dominio, aplicación, contrato y ArchUnit). API `1.0.0`.
- Solicitud al DBA registrada el 2026-12-08 (estado `Solicitada`): resincronizar `lista_idlista_seq` y asignarla como `DEFAULT` de `lista.id_lista`; nueva columna `lista.version BIGINT NOT NULL DEFAULT 1` para bloqueo optimista. Ver `persistencia/solicitudes-dba.md`.
- Documentación de arquitectura completa en `service-template/docs/`.
- Auditoría hacia M0 `audit-monitoring` (ADR-026), para que cada API la copie:
  - dominio: puerto `AuditTrail` con `AuditEntry` y `AuditFieldChange`; `CatalogItem.snapshot()`;
  - aplicación: `AuditContext` (`ScopedValue` con actor, IP, ruta, método, `operationId` y `correlationId`), `ActorType`, `AuditOutcome` y el puerto `FailedWriteAudit`;
  - infraestructura: catálogo validado `smr.audit.aggregates` (`AuditProperties`: obligatorio u opcional, campos secretos, enmascarados y de últimos 4), cifrado híbrido AES-256-GCM + RSA-OAEP-256 con la clave pública de M0 (`AuditPayloadCipher`), mensaje `audit-entry.v1` (`AuditMessage`, `AuditMessageFactory`), comparación de filas (`RowChanges`), `OutboxAuditTrail` (`DATA_CHANGE` en la transacción del cambio) y `OutboxFailedWriteAudit` (`WRITE_REQUEST` en transacción propia, bulkhead `auditFailedWrite` y respaldo en el logger `AUDIT`), con `OutboxEventMapper`;
  - API: `AuditContextFilter` (en la cadena de seguridad, después de la autorización), `AccessAuditFilter` (logger `AUDIT` para escrituras exitosas, `401` y `403`; `WRITE_REQUEST` para escrituras fallidas) y `OperationIdResolver`; `GlobalExceptionHandler` deja el `type` del problema para la auditoría;
  - pruebas de dominio, aplicación, adaptadores, filtros y enlace de configuración, y reglas ArchUnit: sin cifrado ni mensaje de auditoría en dominio y aplicación, y sin interceptores de MyBatis.
- Relay del outbox hacia RabbitMQ (ADR-011):
  - infraestructura (`messaging/outbox/`): `OutboxRelay` (lote `PENDING` con `FOR UPDATE SKIP LOCKED`, `PUBLISHED`, reintento exponencial con jitter o `FAILED`, en una transacción), `OutboxRelayMapper`, `RabbitOutboxMessagePublisher` (publisher confirms, entrega persistente, propiedades AMQP de ADR-010 §3.4 y `mandatory` salvo en `smr.<api>.events`) y `OutboxRelayProperties` (`smr.outbox.relay`);
  - bootstrap: `MessagingConfig` (declara el exchange `direct` `smr.service-template.audit`) y `OutboxRelayScheduler` (en todas las instancias; se detiene después del apagado ordenado del servidor web);
  - dependencia `spring-boot-starter-amqp`; configuración de RabbitMQ importada de `backend-config/rabbitmq-local.properties`;
  - pruebas del relay, del publicador, de la espera entre reintentos, del planificador y del enlace de configuración, y reglas ArchUnit: sin tipos AMQP en dominio, aplicación ni API, y `RabbitTemplate` solo en infraestructura.
- Solicitud al DBA registrada el 2026-12-16 (estado `Solicitada`): `outbox_events` en el esquema local de la plantilla. Ver `persistencia/solicitudes-dba.md`.
- Documentación del 401 de la cadena de seguridad (`api/errores.md`): causas observadas en `WWW-Authenticate` y solución por causa.
- Contrato: respuestas `401` (`Unauthorized`, con cabecera `WWW-Authenticate`), `403` (`Forbidden`) y `500` (`InternalServerError`) declaradas en todas las operaciones de `/v1/catalog-items`. Cambio aditivo, API `1.0.0`.

### Changed

- Auditoría opt-out (ADR-026 §3.6, ajuste del 22/12/2026): todo agregado de negocio que la API escribe se audita y M0 decide qué guarda con `audit_policies`:
  - infraestructura: anotación `@AuditExempt` (`infrastructure/audit/`), con causa cerrada (`SYNCHRONIZED_COPY`, `READ_MODEL`, `TECHNICAL_DATA`) y explicación, como única forma de que un adaptador de un puerto `*Repository` no audite;
  - regla ArchUnit `shouldAuditEveryAggregateRepositoryAdapter`: todo adaptador de infraestructura que implementa un `*Repository` de `domain.port` usa `AuditTrail` o lleva `@AuditExempt`; `AuditCoverageRuleTest` prueba la regla con adaptadores de muestra;
  - `smr.audit.aggregates` lleva todo agregado auditado (todos salvo los exentos); los comentarios de `AuditProperties` y `application.yml` lo dicen.

- ⚠ Auditoría con el formato del DBA (`audit-entry.v1` 2.0.0, ADR-026 y ADR-030 §5 punto 13), 2026-12-22:
  - la entrada es una fila de `audit_outbox` (`AuditOutboxRow`, `AuditOutboxMapper`), no un mensaje en `outbox_events`; la arma `AuditOutboxRowFactory` (antes `AuditMessageFactory`) y la guardan `AuditOutboxTrail` y `AuditOutboxFailedWriteAudit` (antes `OutboxAuditTrail` y `OutboxFailedWriteAudit`);
  - sin cifrado: `changes` y `client_ip` en claro; las columnas `*_enc` y los campos sensibles como `"changed"`, las cuentas con los últimos 4 dígitos, sin secretos ni `*_hash` (salvo `hash-fields`); los campos se registran con el nombre de la columna (`snake_case`);
  - `result_code` (`AuditResultCode`: `OK`, `FAILED`, `DENIED`, `ERROR`), `error_code` desde el tipo del problema, `version_from`/`version_to`, y tipo de actor, `operation_id`, `client_id`, `on_behalf_of` y `problem_type` en `details`;
  - `AuditContext.requestPath` pasa a `route`, con la ruta con plantilla que da `OperationIdResolver`; una escritura fallida que no corresponde a ninguna operación va solo al logger `AUDIT`;
  - `AuditEntry` lleva `aggregatePublicId`, `versionFrom` y `versionTo`;
  - `smr.audit`: nuevo `source-api` (`M01` … `M11`); se quitan `producer`, `public-key-location`, `key-version`, `audit-class` y `default-active` (M0 decide con `audit_policies`);
  - el relay atiende `outbox_events` y `audit_outbox` (`OutboxRelaySource`, un `OutboxRelay` por tabla) con los estados del DBA: `FAILED` se reintenta y `DEAD` es el final (`markDead`, antes `markFailed`). En `audit_outbox` publica la fila en JSON sin sus columnas de control;
  - las escrituras de `CatalogItem` requieren `audit_outbox` en la base local: hasta que el DBA la cree, responden `500`.

- ⚠ Puerto `CatalogItemRepository`: `update` y `updateStatus` reciben el estado anterior y el nuevo (ADR-026 §3.5.1). Las escrituras de `CatalogItem` requieren `outbox_events`: hasta que el DBA la cree en la base local, registrar, actualizar o desactivar responde `500`. No cambia el contrato REST.
- ⚠ `server.servlet.context-path: /${spring.application.name}`: la ruta llega completa desde el gateway (ADR-022 §3.1). Todas las rutas, incluidas las sondas de Actuator y Swagger UI, quedan bajo `/service-template`; `servers` del contrato declara el mismo prefijo.
- `server.forward-headers-strategy: framework`: la IP de origen sale de `X-Forwarded-For` del gateway (ADR-022).
- La configuración requería la clave pública de M0 en `backend-config/audit-monitoring/audit-public.pem` (ya no desde el 2026-12-22).

- El 401 de la cadena de seguridad (token ausente o inválido) responde `ProblemDetail` (`application/problem+json`) en lugar de cuerpo vacío, mediante `ProblemDetailAuthenticationEntryPoint`; se conserva la cabecera `WWW-Authenticate`.
- `SecurityConfig` usa `@EnableMethodSecurity(proxyTargetClass = true)` porque los controladores implementan interfaces generadas.
- Spring Boot baja de 4.2.0 a 4.1.3 (Jackson 3.1.8, Spring Framework 7.0.11), alineado al stack de referencia de la arquitectura: CIB seven 3.0 (motor de M08) requiere Spring Boot 4.1 y aún no soporta 4.2 ni Jackson 3.2. Se sube a 4.2 cuando CIB seven lo soporte.
- Maven Wrapper 3.3.4 (`only-script`, sin `maven-wrapper.jar`) con Maven 3.9.16 fijado por SHA-256: los comandos pasan a `./mvnw` y la imagen de construcción del `Dockerfile` pasa de `maven:3.9-eclipse-temurin-25` a `eclipse-temurin:25-jdk` con `./mvnw`.

### Deprecated

### Removed

- `AuditPayloadCipher`, `AuditMessage` y `AuditClass`: el mensaje de auditoría ya no se cifra con la clave pública de M0 ni declara si el agregado es obligatorio (2026-12-22).

### Fixed

- La aplicación no arrancaba, por tres errores que las pruebas no detectaban. `ServiceTemplateApplicationTest` ahora arranca la aplicación completa:
  - `AuditMessageFactory` tiene dos constructores: se marca el público con `@Autowired`;
  - `@MapperScan` no incluía `OutboxRelayMapper`: ahora cubre todo `infrastructure`;
  - `MessagingConfig` fallaba al declarar el exchange de auditoría (`ClassCastException`).
- Swagger UI no mostraba el botón **Authorize**: la especificación generada por springdoc no definía el esquema `bearerAuth` (solo lo referenciaba). Se declara con `@SecurityScheme` en `OpenApiConfig`.

### Security

- Endpoints de catálogo protegidos con JWT y `@PreAuthorize` por scope (`SCOPE_catalog-items:read` / `SCOPE_catalog-items:write`).
