# ADR-016: Catálogo común de errores `ProblemDetail` con tipos estables por API

- **Estado:** Aceptado
- **Fecha:** 2026-12-09
- **Contexto / Módulo afectado:** Todas las APIs de SMR · `*-domain` (código de problema en las excepciones), `*-api` (`GlobalExceptionHandler`, contrato OpenAPI), `*-bootstrap` (respuesta `401`), `*-contract-tests`
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

ADR-005 obliga a responder los errores como `ProblemDetail` (RFC 9457), y `estandares-codigo.md` fija qué estado HTTP corresponde a cada subtipo de excepción (`404`, `409`, `422`). Hoy `service-template` responde siempre `type: about:blank`, así que un consumidor no puede distinguir dos errores de negocio con el mismo estado sin interpretar el texto en español. Por ejemplo, "la convocatoria está cerrada" y "el monto supera el tope" son ambos `422`.

Faltan además:
- un identificador que relacione la respuesta con los logs y trazas;
- una forma común de reportar errores de validación;
- tipos para los casos que ya definen otros ADR: idempotencia (ADR-009), dependencias caídas (Resilience4j) y límite de peticiones.

Restricciones:

- No hay librerías comunes: cada API implementa el catálogo por su cuenta siguiendo esta convención.
- `*-domain` no conoce HTTP (ADR-001): puede declarar un código de negocio, pero no un estado HTTP ni una URI.
- Nada de PII, trazas internas, SQL ni valores rechazados en las respuestas (`estandares-codigo.md` §3 y §4).
- Los nombres técnicos van en inglés y los textos para el usuario en español (ADR-006).

## 2. Opciones Evaluadas

1. **`type` como URN estable por API, con catálogo común y catálogo de negocio propio (Elegida).**
   - Ventajas:
     - el consumidor distingue cada error por un identificador que no cambia;
     - el formato es el estándar RFC 9457, sin envoltorios propios;
     - no exige publicar un sitio web de documentación de errores.
   - Desventajas: hay que mantener el catálogo y documentarlo en el contrato.
2. **`type` como URL resoluble (por ejemplo `https://errors.smr…/contest-closed`).**
   - Ventajas: el RFC lo recomienda cuando la URL apunta a documentación.
   - Desventajas: obliga a publicar y mantener ese sitio. Una URL que no resuelve confunde más que una URN.
   - Descartada por ahora; se puede migrar a URL si se publica un portal de documentación.
3. **Mantener `about:blank` y agregar una propiedad `code`.**
   - Descartada: duplica el papel de `type` y se aparta del estándar.
4. **Un formato de error propio en lugar de `ProblemDetail`.**
   - Descartada: contradice ADR-005.

## 3. Decisión Tomada

### 3.1 Forma de la respuesta

Toda respuesta de error se envía con `Content-Type: application/problem+json` y estos miembros:

| Miembro | Contenido |
| :------ | :-------- |
| `type` | URN del tipo de problema (§3.2). Es lo que el consumidor usa para decidir. `about:blank` no se usa |
| `title` | Resumen en español, **fijo por tipo** |
| `status` | Estado HTTP, igual al de la respuesta |
| `detail` | Explicación en español de esta ocurrencia. Sin PII ni valores enviados por el usuario |
| `instance` | Ruta de la petición (por ejemplo `/v1/contests/42`) |
| `correlationId` | Valor de `X-Correlation-Id` de la petición, para buscar en logs y trazas |
| `errors` | Solo en errores de validación: una entrada por campo con `detail` y su ubicación (`pointer`, `parameter` o `header`) |

**Ubicación en `errors`:**
- **Cuerpo:** `pointer` es un JSON Pointer al campo, por ejemplo `#/totalAmount`.
- **Parámetros de ruta o consulta:** `parameter` lleva el nombre del parámetro.
- **Cabeceras:** `header` lleva el nombre de la cabecera, por ejemplo `Idempotency-Key`.
- **Valores rechazados:** no se devuelven.

**Nunca se incluyen** trazas, nombres de clases, SQL, nombres de tablas, hosts internos ni la respuesta de otra API o proveedor.

### 3.2 Formato de `type`

- **Problemas comunes** (iguales en todas las APIs): `urn:smr:problem:common:<code>`.
- **Problemas de negocio de una API:** `urn:smr:problem:<api>:<code>`, donde `<api>` es el mismo nombre técnico de los exchanges (ADR-010). Ejemplo: `urn:smr:problem:contest-submission-evaluation:contest-closed`.
- **`<code>`:** en inglés, en `kebab-case`, describe la condición y usa los términos de `glosario.md`.

### 3.3 Catálogo común

| `<code>` | Estado | `title` | Cuándo |
| :------- | :----- | :------ | :----- |
| `validation-error` | 400 | Solicitud inválida | Bean Validation del contrato, parámetros o cabeceras obligatorias ausentes o inválidas (lleva `errors`) |
| `malformed-request` | 400 | Solicitud mal formada | Cuerpo que no se puede leer como JSON o tipos incompatibles |
| `unauthenticated` | 401 | No autenticado | Token ausente, vencido, de otro emisor, *ID token* o `client_id` no permitido (ADR-015) |
| `forbidden` | 403 | Acceso denegado | Falta el scope o el rol, o el recurso no pertenece al usuario |
| `resource-not-found` | 404 | Recurso no encontrado | Respaldo de `ResourceNotFoundException` sin código propio |
| `route-not-found` | 404 | Ruta no encontrada | La ruta no existe |
| `method-not-allowed` | 405 | Método no permitido | — |
| `not-acceptable` | 406 | Formato no aceptable | — |
| `concurrency-conflict` | 409 | Conflicto de concurrencia | La `version` no coincide (bloqueo optimista) |
| `idempotency-request-in-progress` | 409 | Solicitud en curso | Misma `Idempotency-Key` mientras la primera sigue en proceso (ADR-009) |
| `payload-too-large` | 413 | Contenido demasiado grande | — |
| `unsupported-media-type` | 415 | Tipo de contenido no soportado | — |
| `business-rule-violation` | 422 | Regla de negocio no cumplida | Respaldo de `BusinessRuleViolationException` sin código propio |
| `idempotency-key-reused` | 422 | Clave de idempotencia reutilizada | Misma `Idempotency-Key` con otro contenido (ADR-009) |
| `rate-limited` | 429 | Demasiadas solicitudes | Rate limiting; lleva la cabecera `Retry-After` |
| `internal-error` | 500 | Error interno | Fallo técnico no controlado |
| `dependency-unavailable` | 503 | Servicio no disponible temporalmente | Circuito abierto, timeout o bulkhead lleno hacia una dependencia; lleva `Retry-After` cuando se conoce |

### 3.4 Problemas de negocio de cada API

- **En `*-domain`:** cada excepción concreta declara su código de problema (`<code>`) como un texto estable, sin estado HTTP ni URI. Por ejemplo, `ContestClosedException` declara `contest-closed`. Si no lo declara, se usa el respaldo común de su subtipo semántico.
- **El estado HTTP** lo sigue determinando el subtipo semántico (`ResourceNotFoundException` → `404`, `BusinessRuleViolationException` → `422`, `ConcurrencyConflictException` → `409`).
- **En `*-api`:** `GlobalExceptionHandler` arma el `type` con el nombre técnico de la API y el código. El `title` fijo de cada código vive en el catálogo de errores de la API, en `*-api`. El `detail` es el mensaje en español de la excepción.
- **Excepciones de otras APIs:** un error recibido de otra API o proveedor se traduce en la capa anti-corrupción a una excepción propia o a `dependency-unavailable`. Nunca se reenvía su `ProblemDetail`.

### 3.5 El catálogo es parte del contrato

- Cada API declara el esquema `ProblemDetail` de §3.1 en su OpenAPI, una copia por API porque no hay librerías comunes. Cada operación declara sus respuestas de error, con al menos un ejemplo por tipo de negocio.
- Cada API mantiene la tabla de sus problemas de negocio (`type`, estado, `title`, cuándo ocurre) en la documentación del servicio (`<servicio>/docs/`), generada con `/documentar`.
- **Cambios compatibles:** agregar un tipo nuevo.
- **Cambios incompatibles:** quitar un tipo, renombrarlo o cambiar su estado. Siguen las reglas de cambios incompatibles del contrato y se revisan con `/analisis-impacto-contrato`.
- **Consumidores:** deciden por `type`. Ante un `type` desconocido, actúan según `status`.

### 3.6 Logs

- **`4xx`:** `log.warn` con `type` y `correlationId` (lo rige `estandares-codigo.md` §4).
- **`5xx`:** `log.error` con la excepción completa en el log, nunca en la respuesta.
- **PII:** no se registra el `detail` si contiene PII; en ese caso, solo el `type`.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - el frontend y las otras APIs reaccionan a cada error sin interpretar el texto;
  - el `correlationId` permite ir de una queja a la traza;
  - todas las APIs responden igual a los errores comunes.
- **Riesgos / Compensaciones:**
  - cada API copia el esquema y el catálogo común: una corrección del catálogo común debe aplicarse en todas las APIs;
  - el `title` fijo por tipo obliga a registrar cada código nuevo en el catálogo de la API.
- **Cambios que requiere `service-template`** (al implementar, no en este ADR):
  - reemplazar `about:blank` por las URN;
  - agregar `instance` y `correlationId`;
  - pasar `errors` a `pointer`, `parameter` y `header`;
  - agregar el código de problema a `DomainException`;
  - hacer que la respuesta `401` de la cadena de seguridad incluya `type` y `correlationId`.
- **Verificación:**
  - **Pruebas del `GlobalExceptionHandler`:** una por tipo del catálogo común y una por código de negocio. Cada una verifica `type`, `status`, `title` y la ausencia de trazas.
  - **Pruebas de contrato:**
    - toda respuesta de error usa `application/problem+json` y cumple el esquema;
    - los ejemplos del OpenAPI son válidos.
  - **Prueba de seguridad:**
    - la respuesta `401` usa `urn:smr:problem:common:unauthenticated`;
    - la respuesta `403` usa `forbidden`.
  - **ArchUnit:** `*-domain` no depende de `org.springframework.http`.
  - **Reglas:** `.claude/rules/estandares-codigo.md` (§3) y `.claude/rules/api-openapi.md` apuntan a este ADR.
