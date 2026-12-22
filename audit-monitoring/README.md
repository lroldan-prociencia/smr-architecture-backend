# M0 · `audit-monitoring` — Auditoría y monitoreo

Microservicio de **SMR (SmartSIG Robustecido)** de PROCIENCIA. Registra y consulta la auditoría de todo el sistema: cambios de datos, escrituras fallidas y sesiones de usuario.

| | |
| :-- | :-- |
| Módulo | M0 |
| Ruta pública | `/audit-monitoring/v1/...` (detrás del API Gateway) |
| Base de datos | `smartsig` · esquema `ssg_audit` · usuario `svc_m00_audit` |
| Estado | En desarrollo (`0.0.1-SNAPSHOT`) |

## Qué hace

- **Recibe la auditoría de todas las APIs por cola.** Cada API guarda la entrada en su propio `audit_outbox`, en la misma transacción del cambio, y la publica en su exchange `smr.<api>.audit`. M0 la consume de la cola `smr.audit-monitoring.audit-entries` y la inserta sin duplicar (por `source_event_id`).
- **Guarda tres tipos de entrada** en `ssg_audit.audit_entries`:
  - `DATA_CHANGE`: cambios en agregados auditados, solo los campos que cambiaron;
  - `WRITE_REQUEST`: escrituras que fallaron (`4xx` salvo `401`/`403`, y `5xx`);
  - `SESSION`: inicios de sesión y otros hechos de sesión, solo de M01.
- **Administra qué se audita** (`audit_policies`). Los agregados obligatorios se fijan por configuración; los opcionales se «matriculan» o «quitan» desde la pantalla de M0, que descarta al consumir las entradas de los opcionales inactivos.
- **Ofrece la ventana de monitoreo** `GET /v1/audit-entries`, solo para la UTI (rol `smr-auditor`). Incluye el consumo de servicios externos de M10 y M07.

## Qué no hace

- No lee CloudWatch, Cognito ni pgAudit: esos registros se consultan en CloudWatch.
- No publica eventos y no tiene outbox ni inbox.
- Ninguna otra API tiene acceso a `ssg_audit`: M0 es su único dueño.

## Reglas de privacidad

- Los secretos nunca entran en la auditoría.
- Los campos cifrados (`*_enc`) y los sensibles se registran solo como `"changed"`, sin su valor. Las cuentas bancarias, con los últimos 4 dígitos.
- La auditoría nunca protege un dato menos que su tabla de origen.

## Contratos

| Contrato | Ubicación |
| :-- | :-- |
| Mensaje `audit-entry.v1` (AsyncAPI 3.0) | [audit-monitoring-api/src/main/resources/asyncapi/audit-monitoring-audit-entries.yaml](audit-monitoring-api/src/main/resources/asyncapi/audit-monitoring-audit-entries.yaml) |
| API REST (OpenAPI) | `audit-monitoring-api/src/main/resources/openapi/audit-monitoring-v1.yaml` (por crear) |

El contrato del mensaje es compartido por todas las APIs productoras: un cambio incompatible exige publicar `v2` en paralelo (ADR-013).

## Estructura

Arquitectura hexagonal en módulos Maven, a partir de `service-template`:

```
audit-monitoring/
├── audit-monitoring-domain/          # Modelo y puertos, sin frameworks
├── audit-monitoring-application/     # Casos de uso
├── audit-monitoring-infrastructure/  # MyBatis, RabbitMQ, Redis
├── audit-monitoring-api/             # REST (OpenAPI) y contrato AsyncAPI
├── audit-monitoring-bootstrap/       # Spring Boot y pruebas ArchUnit
├── audit-monitoring-contract-tests/  # Pruebas de contrato
└── docs/                             # CHANGELOG y solicitudes al DBA
```

## Cómo compilar

Requiere JDK 25. Desde esta carpeta:

```
./mvnw -q -o clean test
```

## Configuración

Las credenciales no van en Git. En local se leen de `backend-config/` (carpeta fuera del repositorio, indicada con `BACKEND_CONFIG_DIR`). En QA y producción llegan como variables de entorno desde AWS Secrets Manager.

Necesita PostgreSQL (`ssg_audit`), RabbitMQ (vhost `smr`) y Redis.

## Despliegue

- Imagen Docker (puerto `8080`) en EKS, detrás de Amazon API Gateway.
- Sondas: `/audit-monitoring/actuator/health/liveness` y `/audit-monitoring/actuator/health/readiness`.
- Logs en JSON por la salida estándar hacia CloudWatch.

## Base de datos

El esquema lo crea y mantiene el DBA con Flyway, en su propio repositorio. Este servicio no ejecuta DDL: solo `SELECT`, `INSERT`, `UPDATE`, `DELETE` y funciones. Los pedidos al DBA están en [docs/persistencia/solicitudes-dba.md](docs/persistencia/solicitudes-dba.md).

## Decisiones de arquitectura

Las reglas comunes y los ADR de SMR están en el repositorio de arquitectura de SMR. Los que aplican a este servicio son:

- **ADR-026:** auditoría en M0 con esquema único `ssg_audit` alimentado por cola.
- **ADR-030:** estándar de base de datos del DBA (`audit_outbox`, `public_id`, `util.set_context`).
- **ADR-010, ADR-011 y ADR-013:** RabbitMQ, relay del outbox y contratos de eventos.
- **ADR-016:** catálogo de errores `ProblemDetail`.
- **ADR-022 y ADR-029:** entrada por el gateway y validación del token de M01.

## Cambios

Ver [docs/CHANGELOG.md](docs/CHANGELOG.md).
