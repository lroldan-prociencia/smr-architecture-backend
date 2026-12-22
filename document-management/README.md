# M11 · `document-management` — Gestión de documentos

Microservicio de **SMR (SmartSIG Robustecido)** de PROCIENCIA. Guarda los documentos del sistema con sus versiones, controla quién puede descargarlos y gestiona la firma digital con FIRMA PERÚ.

| | |
| :-- | :-- |
| Módulo | M11 |
| Ruta pública | `/document-management/v1/...` (detrás del API Gateway) |
| Base de datos | `prociencia` · esquema `ssg_documents` · usuario `svc_m11_documents` |
| Estado | En diseño: por ahora solo tiene documentación |

## Qué hace

- **Documentos y versiones** (`Document`, `DocumentVersion`, `DocumentType`). Un documento es un archivo con sus versiones, no una carpeta. El tipo de documento fija el tamaño máximo y los tipos de contenido permitidos.
- **Almacenamiento en S3 privado**, nunca en la base ni en EFS. Clave opaca `documents/<documentId>/<documentVersionId>`, cifrado KMS y versionado.
- **Subida directa desde el frontend** con URL prefirmada a un bucket de cuarentena. Al confirmar, una tarea valida tamaño, tipo por contenido y antimalware, y calcula el SHA-256. La versión queda `AVAILABLE` o `REJECTED`.
- **Descarga autorizada por la API dueña.** La URL prefirmada dura 5 minutos. Para un documento con dueño, decide la API dueña (`POST /v1/document-access-decisions`). Solo lo `PUBLIC` se abre sin sesión.
- **Enlaces de documento** (`DocumentLink`): muestran una versión en otro agregado sin copiarla. El acceso por el enlace lo decide la API destino.
- **Firma digital con FIRMA PERÚ** (`SignatureRequest`): firma PAdES del firmante esperado, con tokens de un solo uso y verificación del archivo firmado.

## Rutas sin token

Son las únicas de este servicio que no piden JWT:

- `/v1/signature-callbacks/**`: las llama el componente local de FIRMA PERÚ, protegidas con tokens de un solo uso emitidos por el backend;
- `/v1/public-documents/**`: documentos públicos.

## Integraciones

- **Upstream de las APIs con documentos** (M01, M02, M03, M06): les da espacios de subida y URL de descarga por operaciones internas.
- **Eventos** en `smr.document-management.events`: `document.available.v1`, `document.rejected.v1`, `document.signed.v1` y `signature-request.failed.v1`.
- **Tareas** en `smr.document-management.tasks` (validación de archivos).
- **M01 `platform-security`:** le pide el DNI del firmante, sin guardarlo.
- **M0 `audit-monitoring`:** le envía su auditoría por `audit_outbox`.
- **FIRMA PERÚ:** por el cliente `FirmaPeruClient` (capa anticorrupción), con credenciales en la configuración.

## Estructura

Arquitectura hexagonal en módulos Maven, a partir de `service-template`. La API y el worker de validación se despliegan por separado.

```
document-management/
├── document-management-domain/          # Modelo y puertos, sin frameworks
├── document-management-application/     # Casos de uso
├── document-management-infrastructure/  # MyBatis, S3, RabbitMQ, FIRMA PERÚ
├── document-management-api/             # REST (OpenAPI)
├── document-management-bootstrap/       # Spring Boot y pruebas ArchUnit
├── document-management-contract-tests/  # Pruebas de contrato
└── docs/                                # CHANGELOG y solicitudes al DBA
```

## Configuración

Las credenciales no van en Git. En local se leen de `backend-config/` (carpeta fuera del repositorio, indicada con `BACKEND_CONFIG_DIR`). En QA y producción llegan como variables de entorno desde AWS Secrets Manager.

Necesita PostgreSQL (`ssg_documents`), RabbitMQ (vhost `smr`), los buckets de S3 (documentos y cuarentena) y las credenciales de FIRMA PERÚ.

## Base de datos

El esquema lo crea y mantiene el DBA con Flyway, en su propio repositorio. Este servicio no ejecuta DDL: solo `SELECT`, `INSERT`, `UPDATE`, `DELETE` y funciones. Los pedidos al DBA están en [docs/persistencia/solicitudes-dba.md](docs/persistencia/solicitudes-dba.md).

**Pendiente con el DBA:** crear `ssg_documents` y `svc_m11_documents`, y mover ahí las tablas de documentos que hoy están en `ssg_security` (ADR-030 §5).

## Pendientes

- Confirmar con PROCIENCIA la TSA para firmar con nivel `T`; mientras tanto, nivel `B`.
- Definir si los trámites que hoy pasan por el SGD se hacen solo en SMR.

## Decisiones de arquitectura

Las reglas comunes y los ADR de SMR están en el repositorio de arquitectura de SMR. Los que aplican a este servicio son:

- **ADR-028:** documentos como API propia, fuera de M01.
- **ADR-025:** almacenamiento en S3, URL prefirmadas, autorización de la API dueña y enlaces estables.
- **ADR-018:** firma digital con FIRMA PERÚ.
- **ADR-020:** migración de los metadatos y archivos de SmartSIG.
- **ADR-026 y ADR-030:** auditoría hacia M0 y estándar de base de datos del DBA.

## Cambios

Ver [docs/CHANGELOG.md](docs/CHANGELOG.md).
