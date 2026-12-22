# Guía de Arquitectura y Desarrollo — Microservicio Backend Java 25

Este repositorio implementa un microservicio **exclusivamente Backend** bajo **Arquitectura Hexagonal (Ports & Adapters)** y **Clean Architecture** multimódulo sobre **Java 25**, **Spring Boot 4.1**, **MyBatis**, **PostgreSQL**, **Spring Data Redis + Spring Cache** y **OpenAPI First** (`openapi-generator` + `springdoc-openapi` + `Bean Validation`).

## Delimitación de Equipos (Backend vs. Frontend vs. DBA)

- **Alcance exclusivo Backend:** Este repositorio pertenece únicamente al equipo Backend. **Prohibido** generar código Frontend (HTML, CSS, JS/TS de interfaz, React, Angular, Vue). La única frontera con consumidores externos (Frontend web, móvil u otros servicios) es el **contrato OpenAPI (`*-api/src/main/resources/openapi/*-v1.yaml`)** y su documentación Springdoc.
- **Permisos exclusivos de datos y ejecución en BD:** El usuario de base de datos del microservicio **solo** opera con permisos DML (`SELECT` en tablas y vistas, `INSERT`, `UPDATE`, `DELETE`) y ejecución de funciones o procedimientos almacenados (`CALLABLE`).
- **Cero DDL en Backend:** La creación o modificación de tablas, columnas, índices, vistas, funciones o procedimientos pertenece exclusivamente al **Administrador de Base de Datos (DBA)**. Está prohibido generar scripts DDL (`CREATE`, `ALTER`, `DROP`, `TRUNCATE`, `GRANT`, `REVOKE`) o incluir migraciones; lo único que el backend hace sobre el esquema es lo que documenta `/solicitud-dba`.
  - **Única excepción — script propuesto al DBA:** la Especificación Técnica de `/solicitud-dba` incluye una **propuesta referencial** de script DDL, solo como bloque ` ```sql ` dentro de `<servicio>/docs/persistencia/solicitudes-dba.md`. El backend nunca lo ejecuta ni lo guarda como archivo `.sql`; el DBA lo valida, ajusta y ejecuta.
- **Estándar de base de datos del DBA (ADR-030):** una base `prociencia`, un esquema `ssg_<x>` y un usuario `svc_mNN_<x>` por servicio. Cada transacción empieza con `util.set_context(entidad, usuario, request_id, trace_id, rol)`; las tablas llevan `id`, `public_id` (lo único que sale del servicio), `entity_id` y `row_version`; los datos personales van cifrados por la aplicación (`*_enc` + `*_hash`) y lo auditable va a `audit_outbox`. Los cambios de esquema son archivos Flyway del repositorio del DBA, nunca de este repositorio.
- **Escalación al DBA:** Si un requerimiento necesita objetos o cambios estructurales en BD, se debe entregar una **Especificación Técnica para el DBA** (con su script propuesto) usando `/solicitud-dba` antes de implementar el mapper MyBatis.

## Estándares Obligatorios y Contexto Global (`.claude/rules/`)

- **Estándares de código (`estandares-codigo.md`) y Glosario (`glosario.md`):**
  - **Nombres e idioma (Regla de Oro):** Inglés técnico (`camelCase` / `PascalCase` / `snake_case`) en todo el código, OpenAPI, caché Redis y BD siguiendo `.claude/rules/glosario.md` (`Contest`, `Submission`, `ContestRepository`, `createContest`, `requestedAmount`, `vw_contest_summary`, `sp_register_submission`). Español reservado exclusivamente para documentación, descripciones funcionales (`summary`/`description`) y mensajes de error de negocio.
  - **Lombok vs. Java 25:** Lombok **prohibido** en `*-domain`; permitido en `*-application` y `*-infrastructure`. Priorizar `record`, `sealed interface`, `switch` exhaustivo con _pattern matching_, `SequencedCollection` y _Text Blocks_ (sin concatenación SQL).
  - **Excepciones:** Las excepciones de dominio heredan de `DomainException` a través de su subtipo semántico (`ResourceNotFoundException` → `404`, `BusinessRuleViolationException` → `422`, `ConcurrencyConflictException` → `409`) y `GlobalExceptionHandler` en `*-api` las traduce a `ProblemDetail` (RFC 9457).
  - **Logs:** Prohibido loguear datos personales (PII) o secretos. Niveles estrictos: `error` (fallos críticos), `warn` (degradación/rechazos/fallback de Redis), `info` (hitos de negocio con IDs opacos).
  - **Pruebas:** Nombres que describen el comportamiento esperado en inglés; **un caso de prueba verifica una sola regla**.
- **Mapa de contextos (`mapa-contextos.md`):** Delimita los Bounded Contexts del ecosistema, integraciones upstream/downstream y uso obligatorio de Capa Anti-Corrupción (ACL) en `*-infrastructure`, con los módulos M0 a M11 y los consumidores externos; los contratos marcados `Por confirmar` aún no están validados.
- **Decisiones de arquitectura (`adr-resumen.md`):** Registro vivo de ADRs vigentes (`ADR-001` a `ADR-008` solo en resumen; desde `ADR-009` con documento en `docs/adr/`) y decisiones pendientes, que ninguna implementación puede contradecir sin aprobación explícita.
- **Reglas por módulo (`paths:`):** `dominio-aplicacion.md`, `infraestructura-persistencia-cache.md`, `api-openapi.md`, `bootstrap-archunit.md`, `patrones-distribuidos-datos.md` y `resiliencia-seguridad-operacion.md` se cargan al trabajar en archivos del módulo correspondiente.

## Patrones de Arquitectura Backend Aplicables

- **Estructura y Datos (`.claude/rules/patrones-distribuidos-datos.md`):**
  - **Base de datos por servicio** y aislamiento modular (compatible con evoluciones **BFF** o **Strangler Fig** adaptando legado en `*-infrastructure`).
  - **Consistencia y concurrencia:** **Idempotencia** (`Idempotency-Key` en endpoints críticos e **Inbox** en consumidores), **Transactional Outbox** en la misma transacción local MyBatis, **Bloqueo Optimista** (`row_version` en SQL -> `409 Conflict`), **CQRS** con _Read Models_ (vistas/consultas) y **Saga** con estado explícito en el módulo dueño y BPM (M08) solo para tareas humanas (ADR-021).
  - **Comunicación asíncrona:** Eventos de integración inmutables (Pub/Sub) y colas con reintentos acotados + Dead Letter Queue (DLQ).
- **Resiliencia, Seguridad y Operación (`.claude/rules/resiliencia-seguridad-operacion.md`):**
  - **Resiliencia:** **Timeout**, **Circuit Breaker** con degradación elegante, **Retry** con backoff exponencial + jitter (solo operaciones idempotentes), **Bulkhead** + pools acotados (HikariCP/Lettuce para Virtual Threads), **Rate Limiting** y **Graceful Shutdown**.
  - **Seguridad (Zero Trust):** Validación JWT OAuth2/OIDC en cada servicio, autorización por recurso (`@PreAuthorize`), tokens servicio a servicio (`client_credentials`/mTLS) y secretos externalizados en `backend/backend-config/*.properties` (carpeta hermana de este repositorio; `${DB_URL:...}`, importada vía `BACKEND_CONFIG_DIR`).
  - **Operabilidad:** Sondas Actuator (`/actuator/health/liveness` y `readiness`), `X-Correlation-Id` en MDC, trazabilidad distribuida (OpenTelemetry), logs JSON estructurados, auditoría (ADR-026: cambios y escrituras fallidas por outbox y cola a `ssg_audit`, cuyo único dueño es M0 `audit-monitoring`; accesos en CloudWatch; sesiones de usuario como `SESSION` en `ssg_audit`, salvo renovaciones e intentos con cuentas inexistentes en el logger `AUDIT` de M01, ADR-029 y ADR-030), _Feature Flags_ tras puertos y `@ConfigurationProperties` validados (`@Validated`).

## Mapa de Módulos y Dependencias Permitidas

- `*-domain`: Núcleo puro de negocio (`model/`, `event/`, `port/`, `exception/`). **Cero dependencias de frameworks, Lombok, Spring Cache o Redis.**
- `*-application`: Orquestación de casos de uso (`command/`, `query/`, `service/`), sagas y coordinación de puertos. Solo depende de `*-domain` (+ `slf4j-api` y Lombok). **Sin Spring:** los servicios son clases planas registradas como `@Bean` en `*-bootstrap/config/`; `@Transactional` va en los adaptadores de `*-infrastructure` y `@PreAuthorize` en `*-api`.
- `*-infrastructure`: Adaptadores secundarios (MyBatis + XML solo DML/vistas/procedimientos, Spring Data Redis + Spring Cache, clientes HTTP con Resilience4j, mensajería). Depende de `*-domain` y `*-application`.
- `*-api`: Adaptadores primarios REST generados con `openapi-generator` desde `src/main/resources/openapi/*-v1.yaml` + `springdoc-openapi` + `Bean Validation` + seguridad (`@PreAuthorize`) + `@RestControllerAdvice` (`ProblemDetail`). Depende de `*-application`.
- `*-bootstrap`: Ensamblaje Spring Boot 4.1, Virtual Threads, pools HikariCP/Redis, OAuth2 Resource Server, Actuator y pruebas **ArchUnit** (`src/test/java/**/architecture/`).
- `*-contract-tests`: Pruebas de contrato sobre los endpoints OpenAPI.

## Estructura de `.claude/` (Configuración de Claude Code)

```
backend/
├── .claude/                                      # Configuración de Claude Code (versionada)    
│   ├── CLAUDE.md                                 # Guía de arquitectura (este archivo, cargado siempre)
│   ├── rules/                                    # Reglas del proyecto (Markdown)
│   │   ├── estandares-codigo.md                  # Global: nombres, Lombok/Java 25, excepciones, logs, pruebas
│   │   ├── glosario.md                           # Global: equivalencias Español ↔ Inglés técnico
│   │   ├── mapa-contextos.md                     # Global: Bounded Contexts e integraciones (ACL)
│   │   ├── adr-resumen.md                        # Global: ADRs vigentes y decisiones pendientes
│   │   ├── dominio-aplicacion.md                 # paths: *-domain, *-application
│   │   ├── infraestructura-persistencia-cache.md # paths: *-infrastructure
│   │   ├── api-openapi.md                        # paths: *-api, *-contract-tests
│   │   ├── bootstrap-archunit.md                 # paths: *-bootstrap
│   │   ├── patrones-distribuidos-datos.md        # paths: *-application, *-infrastructure, *-api
│   │   └── resiliencia-seguridad-operacion.md    # paths: *-infrastructure, *-api, *-bootstrap
│   ├── agents/                                   # Subagentes especializados (frontmatter name/description/tools)
│   │   ├── arquitecto-dominio.md
│   │   ├── especialista-persistencia-cache.md
│   │   ├── especialista-api-contratos.md
│   │   ├── auditor-archunit.md
│   │   └── documentador-backend.md
│   ├── skills/                                   # Skills invocables con /<nombre>
│   │   ├── nuevo-endpoint/SKILL.md
│   │   ├── solicitud-dba/SKILL.md
│   │   ├── revision-pull-request/SKILL.md
│   │   ├── analisis-impacto-contrato/SKILL.md
│   │   ├── crear-adr/
│   │   │   ├── SKILL.md
│   │   │   └── plantilla-adr.md                  # Plantilla oficial de ADR
│   │   ├── escribir-pruebas/SKILL.md
│   │   ├── documentar/SKILL.md
│   │   └── actualizar-guia-ia/SKILL.md
│   ├── hooks/                                    # Scripts registrados en settings.json
│   │   ├── validar-comandos-bash.sh              # PreToolUse/Bash
│   │   └── verificar-compilacion.sh              # PostToolUse/Edit|Write
│   ├── settings.json                             # Compartido por el equipo: permisos allow/ask/deny y hooks
│   └── settings.local.json                       # Personal de cada desarrollador
└── docs/                                         # Guía de IA (ia-backend.docx), su generador (ai/) y ADRs (adr/)
```

La carpeta `.claude/` se versiona para que todo el equipo trabaje con la misma configuración; solo `settings.local.json` queda fuera de Git (`.gitignore`), porque es personal de cada desarrollador. Su contenido también queda documentado en `docs/ia-backend.docx`.

Las reglas **globales** se cargan siempre; las marcadas con `paths:` solo al trabajar en archivos del módulo indicado. Detalle de cada pieza en [Orquestación de Subagentes](#orquestación-de-subagentes-claudeagents), [Hooks](#hooks-claudehooks) y [Skills Disponibles](#skills-disponibles-claudeskills).

## Comandos Rápidos de Verificación

Requisitos: JDK 25. Cada microservicio trae su **Maven Wrapper** (`mvnw`, `mvnw.cmd` y `.mvn/wrapper/`, tipo `only-script`), que fija Maven 3.9.16 con su SHA-256; el repositorio local se declara en `~/.m2/settings.xml`, porque el wrapper no lee el `settings.xml` de un Maven instalado. Ejecutar **desde la carpeta del microservicio** (ej. `service-template/`, donde está el `pom.xml` padre) o añadir `-f service-template/pom.xml`. Usa `-am` para que Maven compile también los módulos de los que depende el módulo indicado; con `-Dtest=...` añade `-Dsurefire.failIfNoSpecifiedTests=false`.

- Compilar módulo puntual (offline): `./mvnw -q -o -pl <modulo> -am test-compile`
- Regenerar fuentes OpenAPI: `./mvnw -q -o -pl <modulo-api> generate-sources`
- Ejecutar pruebas ArchUnit: `./mvnw -q -o -pl <modulo-bootstrap> -am test -Dtest='*Architecture*Test' -Dsurefire.failIfNoSpecifiedTests=false`
- Ejecutar pruebas de contrato: `./mvnw -q -o -pl <modulo-contract-tests> -am test`
- Compilar y probar todo: `./mvnw -q -o clean test`

## Orquestación de Subagentes (`.claude/agents/`)

- `@arquitecto-dominio`: Modelos de dominio puro (`record`, `sealed interface`), excepciones base de contexto, puertos y casos de uso.
- `@especialista-persistencia-cache`: Adaptadores MyBatis (solo DML, vistas y `CALLABLE` con `#{...}` y `<resultMap>`), caché Redis (`@Cacheable`/`@CacheEvict`) y pools/resiliencia.
- `@especialista-api-contratos`: Contratos `openapi/*.yaml`, `openapi-generator`, `Bean Validation`, seguridad `@PreAuthorize`, `ProblemDetail` y `contract-tests`.
- `@auditor-archunit`: Auditoría de fronteras hexagonales, ausencia de DDL y código Frontend, cumplimiento de `.claude/rules/*.md` y ejecución de ArchUnit antes de commit.
- `@documentador-backend`: Documentación de arquitectura por microservicio en `<servicio>/docs/` (solo escribe ahí), derivada del código, versionada con Git + `CHANGELOG.md` (Keep a Changelog/SemVer) + frontmatter (`serviceVersion`, `apiVersion`, `documentedCommit`).

## Hooks (`.claude/hooks/`)

- `validar-comandos-bash.sh` (PreToolUse/Bash): bloquea DDL solo cuando el comando ejecuta SQL (`psql`, `sqlplus`, etc.), herramientas de migración, creación de `.sql`, `ssh`/`scp`/`sudo`, `mvn deploy`/`./mvnw deploy`, `git push --force` y `rm -rf`. Las búsquedas (`grep "DROP"`) y términos de negocio como `Grant` no se bloquean.
- `verificar-compilacion.sh` (PostToolUse/Edit|Write): valida mappers XML con `xmllint` (si existe) y compila offline solo el módulo Maven afectado (con `./mvnw` si el microservicio lo trae).

## Skills Disponibles (`.claude/skills/`)

- `/nuevo-endpoint`: Ejecuta de extremo a extremo la creación de una funcionalidad vertical Backend (Contrato OpenAPI → Dominio/Aplicación → MyBatis DML/Redis → Auditoría ArchUnit).
- `/solicitud-dba`: Genera una especificación técnica estandarizada para el Administrador de Base de Datos cuando un requerimiento necesita nuevas tablas, vistas, columnas, funciones o procedimientos.
- `/revision-pull-request`: Audita cambios locales o de rama antes de un PR (`git diff`, `@auditor-archunit`, cumplimiento de `.claude/rules/*.md` y ArchUnit).
- `/analisis-impacto-contrato`: Detecta _breaking changes_ y valida estándares Springdoc/Bean Validation en `openapi/*.yaml`.
- `/crear-adr`: Documenta una nueva Decisión de Arquitectura en `docs/adr/` y actualiza `.claude/rules/adr-resumen.md`.
- `/escribir-pruebas`: Genera pruebas estandarizadas (JUnit 6 + AssertJ + Mockito / `@WebMvcTest` / ArchUnit) verificando una única regla por test.
- `/documentar [servicio] [completo | release <version>]`: Genera o actualiza `<servicio>/docs/` vía `@documentador-backend` (incremental por defecto desde `documentedCommit`).
- `/actualizar-guia-ia`: Regenera `docs/ia-backend.docx` (documentación de `CLAUDE.md` y de todo `.claude/`) con `docs/ai/generar-ia-backend.py`. **Solo a pedido:** no se ejecuta ni se recomienda por cada cambio de la configuración de Claude Code, sino cuando alguien lo pide. El `.docx` no se edita a mano.
