# Estándares de Código y Arquitectura del Microservicio

Aplica estas reglas transversales en todo el repositorio (código Java 25, OpenAPI, SQL, caché Redis, logs y pruebas):

## 1. Nombres e Idioma (Regla de Oro)

- **Inglés técnico obligatorio:** Rige todo el código fuente (`PascalCase` para clases/records/enums, `camelCase` para métodos/variables/parámetros), contratos OpenAPI (rutas, `operationId`, propiedades JSON en `camelCase`), caché Redis y bases de datos/MyBatis (tablas, columnas, vistas y rutinas propuestas al DBA en `snake_case`, IDs de statements XML en `camelCase`).
  - _Ejemplos:_ `Contest`, `Submission`, `ContestRepository`, `createContest`, `requestedAmount`, `budget_lines`.
- **Español funcional exclusivo:** Se reserva únicamente para documentación (`README.md`, `CLAUDE.md`, Javadoc funcional), descripciones funcionales en OpenAPI (`summary`, `description`) y mensajes de error orientados al negocio.

## 2. Uso de Lombok y Java 25 `record`

- **Dominio (`*-domain`):** **Prohibido** usar Lombok (`@Data`, `@Builder`, `@Getter`, `@Slf4j`, etc.) para mantener el núcleo 100% libre de dependencias externas. Prioriza `record` de Java 25 para Value Objects, Eventos e identificadores inmutables.
- **Aplicación (`*-application`) e Infraestructura (`*-infrastructure`):** Lombok está **permitido** (ej. `@RequiredArgsConstructor`, `@Slf4j`, `@Builder`), aunque debes preferir `record` siempre que el objeto sea un portador de datos inmutable (Comandos, Consultas, DTOs internos o filas de persistencia `ContestRecord`).

## 3. Manejo de Excepciones y Problem Details (RFC 9457)

- **Excepciones de dominio:** Cada microservicio es un contexto acotado y su excepción base es `DomainException` (`domain/exception/`). Toda excepción de negocio hereda de uno de sus subtipos semánticos, que determinan el código HTTP: `ResourceNotFoundException` (`404`), `BusinessRuleViolationException` (`422`) o `ConcurrencyConflictException` (`409`). Ejemplos: `ContestNotFoundException extends ResourceNotFoundException`, `InvalidRequestedAmountException extends BusinessRuleViolationException`. Mensaje funcional claro en español. No crees bases paralelas que extiendan `RuntimeException` directamente: `GlobalExceptionHandler` no las reconocería y responderían `500`.
- **Catálogo de errores (ADR-016):** Cada excepción de dominio concreta declara un código de problema estable en inglés y `kebab-case` (`contest-closed`), sin estado HTTP ni URI. `GlobalExceptionHandler` responde `type` = `urn:smr:problem:<api>:<code>` (o `urn:smr:problem:common:<code>` para los comunes y como respaldo), `title` fijo por tipo, `detail` en español sin PII, `instance` y `correlationId`. Nunca `about:blank`. Los errores de otras APIs se traducen en la ACL, nunca se reenvían.
- **Traducción en capa API (`*-api`):** Ninguna excepción de dominio o técnica debe filtrarse sin control. Un `@RestControllerAdvice` centralizado debe traducir cada excepción de dominio al estándar **RFC 9457 (`org.springframework.http.ProblemDetail`)** con código HTTP semántico (`404`, `422`, `409`), `title`, `detail` en español y propiedades de contexto sin exponer stacktraces internos.

## 4. Trazabilidad y Logs Seguros

- **Privacidad y seguridad:** **Prohibido** registrar datos personales (PII: nombres completos, correos, documentos de identidad, teléfonos, direcciones) o secretos (tokens, contraseñas, cadenas de conexión, API keys). Registra únicamente identificadores técnicos no sensibles (ej. `submissionId`, `correlationId`).
- **Niveles coherentes:**
  - `ERROR`: Fallos técnicos inesperados o indisponibilidad de dependencias críticas que requieren intervención.
  - `WARN`: Situaciones degradadas, reintentos, validaciones de negocio rechazadas o estados inesperados recuperables (ej. fallback de Redis).
  - `INFO`: Hitos relevantes del flujo de negocio (ej. postulación enviada, convocatoria publicada, evento publicado).

## 5. Estándar de Pruebas

- **Nomenclatura descriptiva:** Los métodos de prueba deben escribirse en inglés describiendo claramente el comportamiento esperado y la condición (ej. `shouldThrowInvalidRequestedAmountExceptionWhenRequestedAmountIsZero`).
- **Aislamiento de aserciones:** **Un caso de prueba verifica una sola regla de negocio o comportamiento.** Evita tests monolíticos que validen múltiples escenarios en un mismo método; divide cada variante en su propio `@Test`.

## 6. Características de Java 25: Uso Recomendado y Precauciones

Aplica las características modernas de Java 25 respetando sus límites arquitectónicos:

| Característica                                       | Uso recomendado                                                                                                                                                   | Precaución obligatoria                                                                                                                                                       |
| :--------------------------------------------------- | :---------------------------------------------------------------------------------------------------------------------------------------------------------------- | :--------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Records**                                          | Objetos de valor (`ContestId`, `Money`), comandos/consultas, DTOs internos, respuestas de casos de uso y proyecciones de lectura.                                   | **No** usar `record` para entidades con estado mutable que evolucionan durante su ciclo de vida.                                                                             |
| **Sealed interfaces y classes**                      | Jerarquías cerradas de resultados de casos de uso y eventos de dominio (`SubmissionResult` -> `Submitted`, `Rejected`, `Pending`).                                       | Limitar estrictamente a jerarquías que realmente son cerradas y conocidas en tiempo de compilación.                                                                          |
| **Pattern matching en `switch`**                     | Tratar de forma exhaustiva todas las variantes de un `sealed type` o `enum` sin rama `default` innecesaria.                                                       | Preferir siempre el `switch` exhaustivo frente a cadenas de `if / instanceof`.                                                                                               |
| **Virtual threads**                                  | Servicios y adaptadores con alta espera de E/S (llamadas HTTP salientes, consultas MyBatis, operaciones Redis) habilitando `spring.threads.virtual.enabled=true`. | Los límites de concurrencia hacia recursos externos se siguen controlando con **mamparos (bulkheads)** y tamaños máximos en **pools de conexiones** (HikariCP / Redis).      |
| **Colecciones secuenciadas (`SequencedCollection`)** | Acceso limpio y ordenado al primer y último elemento (`getFirst()`, `getLast()`, `reversed()`) sobre listas o conjuntos ordenados.                                | Confirmar compatibilidad con las librerías de serialización o mapeo utilizadas (Jackson / MyBatis) antes de exponer interfaces secuenciadas en DTOs.                         |
| **Text blocks (`"""`)**                              | Plantillas JSON, mensajes estructurados y datos o _payloads_ de prueba.                                                                                           | El SQL de producción vive **solo** en los XML de `src/main/resources/mapper/` (sin `@Select`/`@Update` en interfaces Mapper). **Prohibido** construir SQL concatenando o interpolando entrada del usuario (usar siempre `#{...}` en MyBatis). |
