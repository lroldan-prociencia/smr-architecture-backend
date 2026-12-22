# M01 · `platform-security` — Seguridad y datos maestros

Microservicio de **SMR (SmartSIG Robustecido)** de PROCIENCIA. Gestiona usuarios, accesos y roles, además de personas, instituciones, catálogos y notificaciones.

| | |
| :-- | :-- |
| Módulo | M01 |
| Ruta pública | `/platform-security/v1/...` (detrás del API Gateway) |
| Base de datos | `smartsig` · esquema `ssg_security` · usuario `svc_m01_security` |
| Estado | En desarrollo (`0.0.1-SNAPSHOT`) |

## Módulos internos

Los módulos no se acceden entre sí directamente (lo verifica ArchUnit).

| Módulo | Qué hace |
| :-- | :-- |
| `access` | Usuarios, contraseña, segundo factor, equipo confiable, sesiones, roles, menús y emisión del token |
| `person` | Personas, instituciones y datos bancarios. Es el único que los escribe en SMR |
| `catalog` | Catálogos comunes: ubigeo, país, tipo de documento, sexo, áreas OCDE |
| `notification` | Plantillas de mensajes y envío de notificaciones |

## Identidad de los usuarios

| | |
| :-- | :-- |
| Contraseña | Argon2 |
| Roles | Globales, varios por usuario (`smr-<role>`). Sin permisos por acción en la primera versión |
| Menús | Se asignan por rol y solo sirven para mostrar opciones: no autorizan |
| Segundo factor | Código de 6 dígitos por correo, para todos. Vence en 15 minutos y admite 5 intentos. Un equipo confiable no lo pide durante 15 días |
| Token | JWT `RS256` de 15 minutos, emitido con el servidor de autorización de Spring Security 7. Lleva una sola API en `aud` (`smr-<api>`) y los claims `sub`, `roles` y `sid`, sin datos personales |
| Validación | La hace cada API con la clave pública del JWKS de M01, que solo se expone por la red interna. El gateway no valida el token |
| Sesión | Renovación con token opaco rotativo en cookie `HttpOnly`/`Secure`/`SameSite=Strict`. Se cierra tras 30 minutos de inactividad y dura como máximo 8 horas. Si se reusa un token de renovación, la sesión se revoca |
| Cognito | Solo autentica aplicaciones (`client_credentials`), no usuarios |

**Rutas sin token:** inicio de sesión, código del segundo factor, renovación y recuperación de la contraseña, con límites por IP y por cuenta.

## Datos personales

- Se guardan cifrados por la aplicación (`*_enc`, AES-GCM), con un hash con clave (`*_hash`, HMAC) para buscarlos.
- Nunca se registran en los logs.
- Las cuentas bancarias se devuelven enmascaradas, salvo con permiso de pagos.

## Integraciones

- **Upstream de todas las APIs:** les entrega personas y catálogos por REST o eventos (`smr.platform-security.events`).
- **M0 `audit-monitoring`:** le envía su auditoría por `audit_outbox` y el exchange `smr.platform-security.audit`, incluidas las sesiones como `SESSION`. Las renovaciones y los intentos con cuentas inexistentes van al logger `AUDIT` (CloudWatch).
- **M11 `document-management`:** decide el acceso a sus documentos (`POST /v1/document-access-decisions`) y entrega el DNI del firmante por una operación interna.

## Estructura

Arquitectura hexagonal en módulos Maven, a partir de `service-template`:

```
platform-security/
├── platform-security-domain/          # Modelo y puertos, sin frameworks
├── platform-security-application/     # Casos de uso
├── platform-security-infrastructure/  # MyBatis, RabbitMQ, Redis, correo
├── platform-security-api/             # REST (OpenAPI)
├── platform-security-bootstrap/       # Spring Boot, servidor de autorización y ArchUnit
├── platform-security-contract-tests/  # Pruebas de contrato
└── docs/                              # CHANGELOG y solicitudes al DBA
```

## Cómo compilar

Requiere JDK 25. Desde esta carpeta:

```
./mvnw -q -o clean test
```

## Configuración

Las credenciales no van en Git. En local se leen de `backend-config/` (carpeta fuera del repositorio, indicada con `BACKEND_CONFIG_DIR`). En QA y producción llegan como variables de entorno desde AWS Secrets Manager.

Necesita:

- PostgreSQL (`ssg_security`), RabbitMQ (vhost `smr`) y Redis;
- la clave privada RSA para firmar tokens (en EKS, un Secret por ambiente);
- las claves AES y HMAC de datos personales;
- el servicio de correo para el segundo factor y las notificaciones.

## Despliegue

- Imagen Docker (puerto `8080`) en EKS, detrás de Amazon API Gateway. Al menos 2 réplicas.
- Sondas: `/platform-security/actuator/health/liveness` y `/platform-security/actuator/health/readiness`.
- El JWKS no se publica en el gateway: desde internet debe responder `404`.
- Logs en JSON por la salida estándar hacia CloudWatch.

## Base de datos

El esquema lo crea y mantiene el DBA con Flyway, en su propio repositorio. Este servicio no ejecuta DDL: solo `SELECT`, `INSERT`, `UPDATE`, `DELETE` y funciones. Los pedidos al DBA están en [docs/persistencia/solicitudes-dba.md](docs/persistencia/solicitudes-dba.md).

**Pendiente:** el DBA está preparando los scripts del segundo factor y del equipo confiable. Esa parte no se implementa hasta recibirlos.

## Decisiones de arquitectura

Las reglas comunes y los ADR de SMR están en el repositorio de arquitectura de SMR. Los que aplican a este servicio son:

- **ADR-017:** M01 como una sola API con módulos internos aislados.
- **ADR-029:** usuarios, credenciales, segundo factor, roles, menús y token en M01; Cognito solo para aplicaciones.
- **ADR-015:** emisores de tokens, scopes y roles.
- **ADR-026:** auditoría hacia M0.
- **ADR-030:** estándar de base de datos del DBA y cifrado de datos personales.
- **ADR-016 y ADR-022:** errores `ProblemDetail` y entrada por el gateway.

## Cambios

Ver [docs/CHANGELOG.md](docs/CHANGELOG.md).
