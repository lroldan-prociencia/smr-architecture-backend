---
paths:
  - "**/*-domain/**"
  - "**/*-application/**"
---

# Reglas de Dominio Puro y Aplicación (Java 25)

## 1. `*-domain`

- **Aislamiento total:** Prohibido importar `org.springframework.*`, `org.apache.ibatis.*`, `jakarta.persistence.*`, `com.fasterxml.jackson.*` / `tools.jackson.*`, `org.slf4j.*` y `lombok.*`. El `pom.xml` del módulo no tiene dependencias de compilación y `HexagonalArchitectureTest` lo verifica.
- **Idioma Java 25:** Prioriza `record` para Value Objects, Comandos, Consultas y Eventos de Dominio; usa `sealed interface` y _Pattern Matching_ en `switch` para estados o resultados de dominio.
- **Inmutabilidad y validación:** Valida invariantes de negocio dentro del constructor compacto de los `record` o métodos de fábrica de las entidades/agregados, lanzando excepciones propias del dominio.
- **Puertos:** Toda interfaz en `domain/port/` debe recibir y retornar tipos del dominio, nunca DTOs de API ni entidades de base de datos.
- **Excepciones:** Toda excepción de `domain/exception/` hereda de `DomainException` **a través de su subtipo semántico**, porque `GlobalExceptionHandler` decide el código HTTP por ese subtipo:

  | Subtipo base                    | HTTP  | Ejemplo                                                      |
  | :------------------------------ | :---- | :----------------------------------------------------------- |
  | `ResourceNotFoundException`     | `404` | `ContestNotFoundException extends ResourceNotFoundException` |
  | `BusinessRuleViolationException`| `422` | `InvalidRequestedAmountException extends BusinessRuleViolationException` |
  | `ConcurrencyConflictException`  | `409` | La lanza el adaptador MyBatis cuando `rowsAffected == 0` con `row_version` |

  Una excepción que extienda `DomainException` directamente se traduce a `422` genérico; no crees jerarquías paralelas (`ContestDomainException extends RuntimeException`).
- **Código de problema (ADR-016):** Cada excepción concreta pasa su código en `kebab-case` al constructor del subtipo (`super("contest-closed", mensaje)`), que `GlobalExceptionHandler` convierte en `urn:smr:problem:<api>:<code>`, con el `title` fijo registrado en el `ProblemCatalog` de `*-api`. Sin código, se usa el respaldo común del subtipo (`resource-not-found`, `business-rule-violation`, `concurrency-conflict`); así queda el conflicto de `version`, que el contrato declara como `concurrency-conflict` común.

## 2. `*-application`

- **Sin Spring:** Los servicios de aplicación son **clases Java planas** (sin `@Service`, `@Component`, `@Transactional`, `@Cacheable` ni `@PreAuthorize`). Solo se permiten `*-domain`, `slf4j-api` y Lombok. ArchUnit (`shouldKeepApplicationFreeOfSpring`) falla si se importa `org.springframework..`.
- **Registro como bean:** Cada servicio de aplicación se registra con un método `@Bean` en `*-bootstrap/src/main/java/.../config/` (ej. `UseCaseConfig`), inyectando las implementaciones de los puertos por constructor.
- **Transacciones:** La demarcación transaccional no vive en `*-application`. Se aplica en el adaptador de `*-infrastructure` que agrupa las escrituras (agregado + `outbox_events` en un mismo método `@Transactional`) o, cuando un caso de uso coordina varios puertos, con un decorador del caso de uso en `*-bootstrap` que usa `TransactionTemplate`.
- **Logs:** `log.info` solo con identificadores técnicos opacos (`submissionId`, `correlationId`), nunca PII.
