---
name: nuevo-endpoint
description: Implementa de extremo a extremo un nuevo endpoint REST o caso de uso en el microservicio hexagonal (OpenAPI -> Dominio/Aplicación -> MyBatis DML/Redis -> Auditoría ArchUnit). Úsalo cuando se pida crear una nueva funcionalidad, operación o recurso API.
---

# Flujo de Implementación Vertical (API-First + Arquitectura Hexagonal + Redis)

Sigue estas 4 fases en orden estricto delegando cada capa a su subagente especialista. **No avances a la siguiente fase si la compilación o las pruebas de la fase actual fallan.**

## Fase 1: Contrato OpenAPI y Generación (`@especialista-api-contratos`)

1. Analiza el requerimiento funcional recibido (`$ARGUMENTS`).
2. Actualiza el archivo `*-api/src/main/resources/openapi/*-v1.yaml` aplicando la Regla de Oro de idiomas:
   - Rutas, `operationId`, parámetros y propiedades JSON en **inglés (`camelCase`)** (ej. `/v1/contests`, `createContest`, `applicantId`, `requestedAmount`).
   - `summary`, `description` de operaciones/campos y ejemplos funcionales en **español**.
   - Códigos de respuesta (`200`/`201`, `400`, `404`, `409`, `422`, `500` con `ProblemDetail` RFC 9457), seguridad y restricciones de **Bean Validation** (`required`, `minLength`, `maxLength`, `pattern`, `minimum`, `maximum`).
3. Ejecuta `mvn -q -o -pl <modulo-api> generate-sources` para generar interfaces y DTOs.

## Fase 2: Dominio Puro y Caso de Uso (`@arquitecto-dominio`)

1. Verifica en `.claude/rules/glosario.md` el término en inglés del concepto; si es nuevo, agrégalo.
2. Crea o actualiza modelos, `record`, `sealed interface`, eventos, puertos de salida y excepciones en `*-domain`, **sin Lombok, Spring, SLF4J ni Redis**. Las excepciones heredan de `ResourceNotFoundException` (`404`), `BusinessRuleViolationException` (`422`) o `ConcurrencyConflictException` (`409`).
3. Implementa el Comando/Consulta (`record`) y el Servicio de Aplicación en `*-application` como **clase Java plana (sin `@Service` ni `@Transactional`)**, invocando únicamente los puertos del dominio y registrando hitos con `log.info` usando solo IDs técnicos opacos.
4. Registra el servicio como `@Bean` en `*-bootstrap/src/main/java/.../config/UseCaseConfig.java`.
5. Genera pruebas unitarias de dominio y aplicación con el estándar de `/escribir-pruebas`.
6. Verifica compilación con `mvn -q -o -pl <modulo-domain>,<modulo-application> -am test`.

## Fase 3: Persistencia MyBatis (Solo DML/Vistas/Rutinas), Caché Redis y Adaptador REST

1. **Verificación de objetos de BD (`@especialista-persistencia-cache`):**
   - Comprueba si las tablas, vistas, funciones o procedimientos requeridos ya existen. El agente no tiene acceso a la BD: **pregunta al usuario** (o usa el catálogo entregado por el DBA) el nombre exacto del objeto y sus columnas/parámetros. Nunca inventes columnas.
   - **Si falta algún objeto o columna en BD (o no hay confirmación):** Detén la implementación SQL, genera la **Especificación Técnica para el DBA** con el formato de `.claude/skills/solicitud-dba/SKILL.md` y continúa únicamente con las capas que no dependan de ese objeto pendiente.
   - Si el endpoint usa `Idempotency-Key` u Outbox, confirma que existen `idempotency_keys` / `outbox_events` (ver decisiones pendientes en `.claude/rules/adr-resumen.md`).
2. **Implementación de Persistencia y Caché (`@especialista-persistencia-cache`):**
   - Implementa el adaptador del puerto en `*-infrastructure`, su interfaz Mapper y su XML en `src/main/resources/mapper/` usando únicamente DML (`SELECT` explícito sin `*`, `INSERT`, `UPDATE` con bloqueo optimista `row_version`, precedido de `util.set_context` (ADR-030), `DELETE`), vistas o llamadas `CALLABLE` con `#{...}` y `<resultMap>`. **Prohibido generar DDL o migraciones** (el único DDL admitido es el script propuesto de `/solicitud-dba`).
   - Declara `@Transactional` en el adaptador (agregado + `outbox_events` en el mismo método) o, si el caso de uso coordina varios puertos, crea un decorador con `TransactionTemplate` en `*-bootstrap`.
   - Solo si el caso de uso cumple uno de los cuatro supuestos de Redis de `.claude/rules/infraestructura-persistencia-cache.md` §2 (ADR-004), o muta entidades ya cacheadas, configura `@Cacheable` / `@CachePut` / `@CacheEvict` en el adaptador de `*-infrastructure` usando claves en inglés y serialización JSON (`*CacheEntry`). TTL y degradación ante fallos de Redis ya están en `CacheConfig`.
3. **Adaptador REST (`@especialista-api-contratos`):**
   - Crea un `@RestController` que implemente la interfaz generada `<Tag>Api` en `*-api/.../api/adapter/`, conectando los DTOs validados con el caso de uso de `*-application` y declarando `@PreAuthorize` en cada método.
   - Las excepciones de dominio ya se traducen a `ProblemDetail` en `GlobalExceptionHandler` por su subtipo; solo agrega un handler si necesitas propiedades de contexto adicionales.
   - Agrega pruebas de contrato en `*-contract-tests` (una regla por caso de prueba, nombres en inglés).

## Fase 4: Auditoría de Arquitectura y Pruebas Finales (`@auditor-archunit`)

Ejecuta los comandos desde la carpeta del microservicio (donde está el `pom.xml` padre).

1. Ejecuta las pruebas de **ArchUnit** en `*-bootstrap` (`mvn -q -o -pl <modulo-bootstrap> -am test -Dtest='*Architecture*Test' -Dsurefire.failIfNoSpecifiedTests=false`) y valida el cumplimiento integral de `.claude/rules/*.md` (incluyendo ausencia total de DDL y migraciones).
2. Ejecuta las pruebas de contrato (`mvn -q -o -pl <modulo-contract-tests> -am test`).
3. Entrega un resumen estructurado en español con:
   - Archivos creados o modificados por módulo.
   - Regiones de caché Redis configuradas o Especificación Técnica para el DBA (si aplica).
   - Resultado de ArchUnit, pruebas de contrato y observaciones de auditoría.

## Fase 5: Documentación Versionada (`@documentador-backend`)

1. Solo si la Fase 4 terminó en verde, ejecuta `/documentar <servicio>` (modo incremental) para actualizar `<servicio>/docs/` (casos de uso, endpoints, errores, mappers, caché) y añadir la entrada en `CHANGELOG.md` bajo `[Unreleased]`.
2. Incluye en el resumen final los documentos actualizados y los `Pendiente` abiertos.
