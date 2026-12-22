# SMR — Arquitectura del backend

**SMR (SmartSIG Robustecido)** reprograma SmartSIG de PROCIENCIA módulo a módulo. Cada módulo es un microservicio con su propio repositorio y su propio esquema de base de datos.

Este repositorio es la **fuente única** de lo que comparten todos los microservicios: las decisiones de arquitectura, las reglas de desarrollo, la configuración de Claude Code y la plantilla para crear servicios nuevos. **No contiene código de negocio:** cada microservicio vive en su propio repositorio `smr-<servicio>`.

## Qué contiene

```
smr-architecture/
├── .claude/              # Fuente de la configuración de Claude Code: reglas, glosario, ADR resumidos, agentes, skills y hooks
├── docs/
│   ├── adr/              # Decisiones de arquitectura completas (ADR-009 en adelante)
│   ├── migracion/        # Especificaciones de migración de datos desde SmartSIG, por módulo
│   ├── entregas-dba/     # Entregas de solicitudes al DBA
│   └── ai/               # Generador de la guía de IA (docs/ia-backend.docx)
├── scripts/              # Sincronización de .claude/ con los repositorios de cada servicio
├── service-template/     # Plantilla base de cada microservicio (no es un módulo de SMR)
└── document-management/  # Documentación de M11 hasta que tenga su propio repositorio
```

## Organización de los repositorios

Todos los repositorios del backend se clonan en la misma carpeta, junto con las carpetas locales de configuración:

```
backend/
├── smr-architecture/        # Este repositorio
├── smr-audit-monitoring/    # M0 · Auditoría y monitoreo
├── smr-platform-security/   # M01 · Seguridad y datos maestros
├── smr-<servicio>/          # Un repositorio por microservicio
├── backend-config/          # Credenciales locales (fuera de Git)
└── backend-fixtures/        # Datos de prueba locales (fuera de Git)
```

Mantener esta estructura es necesario: los servicios buscan sus credenciales en `../backend-config` y el script de sincronización busca los repositorios al lado de `smr-architecture`.

| Módulo | Servicio | Repositorio | Esquema |
| :-- | :-- | :-- | :-- |
| M0 | `audit-monitoring` | `smr-audit-monitoring` | `ssg_audit` |
| M01 | `platform-security` | `smr-platform-security` | `ssg_security` |
| M11 | `document-management` | por crear | `ssg_documents` |

El mapa completo de módulos (M0 a M11) y sus relaciones está en [.claude/rules/mapa-contextos.md](.claude/rules/mapa-contextos.md).

## Decisiones de arquitectura

- El resumen vigente de todas las decisiones está en [.claude/rules/adr-resumen.md](.claude/rules/adr-resumen.md); los documentos completos, en [docs/adr/](docs/adr/).
- Ninguna implementación puede contradecir un ADR aceptado sin aprobación del Tech Lead.
- Las decisiones nuevas se registran **solo aquí**, con la skill `/crear-adr`, y llegan a los servicios al sincronizar.

## Configuración de Claude Code en cada servicio

Cada repositorio de servicio tiene su propio `.claude/`, que se genera desde este repositorio con el script de sincronización:

| Parte | Qué recibe cada servicio |
| :-- | :-- |
| Común (copia exacta) | `settings.json`, agentes, hooks, las reglas por capa y las skills de servicio |
| Recortada (generada) | `adr-resumen.md`, `glosario.md` y `mapa-contextos.md`, solo con lo que le aplica al servicio |
| Propia (no se toca) | El `CLAUDE.md` del servicio y el `settings.local.json` personal |

Para cambiar una regla, un agente o un ADR:

1. Haz el cambio en este repositorio.
2. Sincroniza desde la raíz de `smr-architecture`:

   ```
   python scripts/sincronizar-claude.py             # todos los servicios
   python scripts/sincronizar-claude.py --dry-run   # solo muestra qué cambiaría
   python scripts/sincronizar-claude.py smr-platform-security
   ```

3. Revisa cada repositorio con `git diff` y haz commit en cada uno. El script no hace commit ni push.

Qué ADR, secciones del glosario y contextos recibe cada servicio se define en [scripts/sincronizar-claude.json](scripts/sincronizar-claude.json). Si un elemento configurado ya no existe aquí, el script avisa y no cambia ese repositorio.

La guía de IA (`docs/ia-backend.docx`) se regenera solo a pedido, con `/actualizar-guia-ia`; no hace falta hacerlo tras cada cambio de `.claude/`.

## Crear un microservicio nuevo

1. Crea el repositorio `smr-<servicio>` en `backend/`.
2. Copia el contenido de `service-template/` y renombra los módulos Maven (`<servicio>-domain`, `-application`, `-infrastructure`, `-api`, `-bootstrap` y `-contract-tests`).
3. Cambia la ruta por defecto de `backend-config` de `../../backend-config` a `../backend-config` en los `application*.yml` y en `tools/local-jwt/generate-local-token.sh` (ver [bootstrap-archunit.md](.claude/rules/bootstrap-archunit.md)).
4. Agrega el servicio a [scripts/sincronizar-claude.json](scripts/sincronizar-claude.json) con los ADR, las secciones del glosario y los contextos que le aplican, y sincroniza.
5. Escribe su `.claude/CLAUDE.md` y su `README.md`, tomando como modelo los de `smr-platform-security`.
6. Registra el servicio en [mapa-contextos.md](.claude/rules/mapa-contextos.md) y sus términos en [glosario.md](.claude/rules/glosario.md).

## Reglas comunes

- **Stack:** Java 25 y Spring Boot 4.1, arquitectura hexagonal en varios módulos Maven, PostgreSQL con MyBatis, RabbitMQ para eventos y colas, y Redis como caché.
- **Sin DDL en el backend.** El DBA crea y cambia el esquema con Flyway, en su propio repositorio. Lo que un servicio necesita en la base se pide con `/solicitud-dba`, en `docs/persistencia/solicitudes-dba.md` del servicio.
- **Estándar de base de datos del DBA ([ADR-030](docs/adr/ADR-030-nombre-smr-estandar-bd-dba.md)):** una base `prociencia`, un esquema `ssg_<x>` y un usuario `svc_mNN_<x>` por servicio. Toda transacción empieza con `util.set_context(...)`. Las tablas llevan `public_id`, `entity_id` y `row_version`, y fuera del servicio solo se expone `public_id`.
- **Nombres en inglés** en el código, la API y la base de datos, según el [glosario](.claude/rules/glosario.md). Las descripciones y los mensajes de negocio van en español.
- **Credenciales fuera de Git.** En local van en `backend-config/`; en QA y producción llegan como variables de entorno desde AWS Secrets Manager.
- **Sin código frontend.** La frontera con el frontend y con otros consumidores es el contrato OpenAPI de cada servicio.

## Requisitos

- JDK 25. Cada servicio trae su Maven Wrapper (`mvnw`).
- Python 3.10 o superior, para el script de sincronización y el generador de la guía de IA.
- Para desarrollo local: la base `prociencia` del DBA (AWS desarrollo, por el túnel), RabbitMQ con el vhost `smr`, Redis y la configuración de `backend-config/`.
