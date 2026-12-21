---
name: revision-pull-request
description: Realiza una revisión exhaustiva de los cambios locales o de una rama antes de abrir o aprobar un Pull Request, auditando arquitectura hexagonal, estándares de Java 25, seguridad, MyBatis/Redis y ejecutando ArchUnit.
---

# Revisión Integral de Pull Request (Backend)

Ejecuta este procedimiento paso a paso sobre los cambios actuales del repositorio (`$ARGUMENTS`, o contra `main`/`develop` si no se especifica rama):

## Paso 1: Identificar el Alcance del Cambio

1. Ejecuta `git status` y `git diff --stat` (o `git diff origin/main...HEAD`) para listar todos los archivos creados, modificados o eliminados.
2. Verifica que no existan archivos prohibidos (usa las herramientas **Glob/Grep**, no `grep` por Bash):
   - Scripts DDL o migraciones (`**/*.sql`, `**/db/migration/**`, sentencias `CREATE`/`ALTER`/`DROP`/`TRUNCATE` en mappers XML, dependencias de librerías de migración en `pom.xml`). Se exceptúan los scripts propuestos al DBA dentro de `<servicio>/docs/persistencia/solicitudes-dba.md`.
   - Credenciales, `.env*` o modificaciones no autorizadas en `../backend-config/`.
   - Código Frontend (HTML, CSS, JS/TS de interfaz).

## Paso 2: Delegar Auditoría de Código y Arquitectura (`@auditor-archunit`)

1. Invoca `@auditor-archunit` sobre los archivos modificados para validar:
   - Aislamiento de `*-domain` (cero Spring, MyBatis, Redis, Jackson, SLF4J y **Lombok**) y de `*-application` (cero Spring; servicios registrados como `@Bean` en `*-bootstrap`).
   - Excepciones de dominio heredando de `ResourceNotFoundException` / `BusinessRuleViolationException` / `ConcurrencyConflictException`.
   - **Regla de Oro de Idiomas** y `.claude/rules/glosario.md` (código/SQL/OpenAPI en inglés; documentación/descripciones/errores de negocio en español).
   - Uso correcto de **Java 25** (`record` inmutables, `sealed interface`, `switch` exhaustivo, _Text Blocks_ sin concatenación SQL).
   - Seguridad SQL en MyBatis (`#{...}` en lugar de `${...}`, `<resultMap>` sin `SELECT *`, bloqueo optimista `row_version` en `UPDATE`, `util.set_context` al iniciar la transacción, solo `public_id` hacia afuera y datos personales en `*_enc`/`*_hash`; ADR-030).
   - Caché Redis (`@Cacheable`/`@CacheEvict` solo en `*-infrastructure`, TTL, sin PII, y solo en uno de los cuatro supuestos de ADR-004; Redis sin supuesto que lo justifique es hallazgo).
   - Seguridad Zero Trust (`@PreAuthorize`, `ProblemDetail` RFC 9457, logs sin PII ni secretos).
   - Coherencia con `.claude/rules/adr-resumen.md`.

## Paso 3: Verificación Ejecutable

Desde la carpeta del microservicio (donde está el `pom.xml` padre):

1. Ejecuta compilación y pruebas unitarias de los módulos afectados: `mvn -q -o -pl <modulos-afectados> -am test`.
2. Ejecuta pruebas de arquitectura en `*-bootstrap`: `mvn -q -o -pl <modulo-bootstrap> -am test -Dtest='*Architecture*Test' -Dsurefire.failIfNoSpecifiedTests=false`.
3. Si el diff toca `openapi/*.yaml`, ejecuta `/analisis-impacto-contrato` e incluye su resultado en el dictamen.

## Paso 4: Dictamen del Pull Request

Entrega un reporte estructurado en español con:

- **Estado:** `APROBADO`, `APROBADO CON OBSERVACIONES` o `CAMBIOS REQUERIDOS`.
- **Hallazgos clasificados por severidad** (**Crítico**, **Advertencia**, **Mejora**) con archivo y línea.
- **Checklist de cumplimiento** (ArchUnit, Tests unitarios/contrato, Cero DDL, Cero PII en logs, Documentación).
- **Documentación (Advertencia, no bloqueante):** si el diff cambia código de `*-domain`, `*-application`, `*-api`, `openapi/*.yaml` o `mapper/*.xml` y no toca `<servicio>/docs/` (incluido `CHANGELOG.md` bajo `[Unreleased]`), recomienda ejecutar `/documentar <servicio>`.
- **Guía de IA (Advertencia, no bloqueante):** si el diff cambia `service-template/README.md`, o algún archivo de `.claude/` (incluido `.claude/CLAUDE.md`) es más reciente que `docs/ia-backend.docx`, y no se regenera `docs/ia-backend.docx`, recomienda ejecutar `/actualizar-guia-ia`.
