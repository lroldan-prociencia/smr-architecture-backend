---
paths:
  - "**/*-api/**"
  - "**/*-contract-tests/**"
---

# Convenciones de API, OpenAPI Generator y Bean Validation

## 1. Contrato primero

- **REST:** Toda modificación de endpoints o payloads inicia en `src/main/resources/openapi/<api>-v1.yaml` (OpenAPI 3.1). `openapi-generator` genera las interfaces `<Tag>Api` y los DTOs; el `@RestController` las implementa en `*-api/.../api/adapter/` y nunca se editan las clases generadas.
- **Eventos (ADR-013):** Los eventos de integración que publica la API se documentan en `src/main/resources/asyncapi/<api>-events.yaml` (AsyncAPI 3.0, JSON Schema y un ejemplo por mensaje); todo cambio de evento empieza ahí. `*-contract-tests` valida que cada evento serializado y cada ejemplo cumplan su esquema, y en los consumidores, que la copia fijada del AsyncAPI del productor (`src/test/resources/asyncapi/<producer>/`) se deserialice en su DTO.
- **Cambios:** Todo cambio de contrato se revisa con `/analisis-impacto-contrato` antes del PR.

## 2. Nombres, rutas y operaciones

- **Idioma (ADR-006):** Rutas, `operationId`, propiedades, parámetros, esquemas y valores de `enum` en inglés con los términos de `glosario.md`. `summary`, `description` y ejemplos de `detail` en español.
- **Entrada por el gateway (ADR-022):** La ruta pública es `/<api>/v1/<recurso>`; llega completa a la API, que declara el prefijo una sola vez en `server.servlet.context-path: /<api>` (`*-bootstrap`); los `paths` y los controladores siguen en `/v1/<recurso>`. El contrato declara el prefijo solo en `servers` (`url: /<api>`, con `<api>` igual al nombre del módulo, sin alias). Los consumidores externos entran por `/external/<api>/v1/<recurso>`; el gateway quita `/external`, así que ni el contrato ni la API lo declaran. Las operaciones que solo usan otras APIs llevan `x-smr-internal: true` y el gateway no las publica. CORS lo configura solo el gateway, nunca la API.
- **Rutas:** `/v1/<recurso>` con el sustantivo del glosario en plural y `kebab-case` (`/v1/contests`, `/v1/disbursement-requests`); el recurso hijo va bajo su padre solo si no existe sin él (`/v1/contests/{contestId}/contest-modalities`). Parámetros de ruta `<recurso>Id` en `camelCase` (`contestId`).
- **Métodos:** `GET` lee; `POST` crea (`201` + `Location`); `PUT` reemplaza el recurso completo con `version`; `PATCH` solo si el cambio parcial tiene sentido de negocio; `DELETE` desactiva (eliminación lógica, `204`).
- **Acciones de negocio:** Un cambio de estado con reglas propias es un `POST` sobre el recurso con un verbo en inglés: `POST /v1/submissions/{submissionId}/submit`, `POST /v1/evaluations/{evaluationId}/reassign`. No se cambia un estado editando el campo `status` con `PUT`.
- **`operationId`:** verbo + sustantivo del glosario en `camelCase`, único en la API: `listContests`, `getContest`, `createContest`, `updateContest`, `deactivateContest`, `submitSubmission`.
- **Tags:** uno por agregado, en `PascalCase` plural (`Contests`, `Submissions`), con su `description` en español.
- **Estados y tipos:** `enum` en inglés y `UPPER_SNAKE_CASE`, iguales a los del dominio (`glosario.md` §2). Nunca los códigos del legado SmartSIG.
- **Tipos de datos:**
  - montos como `Money`: `amount` en texto decimal (`type: string`, `pattern: '^-?\d+(\.\d{1,2})?$'`) para no perder precisión en clientes JavaScript, y `currency` con el código ISO 4217 (`PEN`, `USD`); en Java se mapea a `BigDecimal`;
  - fechas `format: date` y fechas con hora `format: date-time` en UTC (ISO 8601);
  - identificadores: solo el `public_id` del recurso (ADR-030), nunca el `id` interno de la tabla; con su tipo y formato (el tipo de `public_id` está por confirmar con el DBA).
  - Toda propiedad lleva `description` y `example`; las cadenas, `maxLength`.
- **Auditoría (ADR-024):** Las operaciones que muestran datos personales llevan `x-smr-personal-data: true`, y las que exportan o descargan archivos con datos personales, `x-smr-export: true`; el filtro de auditoría registra su acceso. La consulta de la auditoría es solo de M0 `audit-monitoring` (`GET /v1/audit-entries`, rol `smr-auditor`, ADR-026): las demás APIs ya no exponen `GET /v1/audit-records`.
- **Datos personales:** Nunca en la ruta ni en parámetros de consulta (quedan en logs de accesos y del gateway): DNI, correo o nombre van en el cuerpo de un `POST .../search`.

## 3. Lecturas y paginación

- **Listas:** Siempre paginadas con `page` (desde 0, por defecto 0) y `size` (por defecto 50, máximo 200). La respuesta es `<Recurso>Page` con `items`, `page`, `size` y `totalElements`, como en `service-template`.
- **Filtros:** Parámetros de consulta opcionales con nombres del glosario (`contestId`, `status`). El orden por defecto se declara en la `description` de la operación.

## 4. Concurrencia e idempotencia

- **Bloqueo optimista (ADR-008):** La respuesta de un agregado mutable incluye `version`; `PUT`, `PATCH` y las acciones de negocio la exigen en el cuerpo. Si no coincide: `409` `concurrency-conflict`.
- **`Idempotency-Key` (ADR-009):** Obligatoria en las operaciones críticas listadas por módulo en `patrones-distribuidos-datos.md` §3. En el contrato:
  - se declara con el parámetro común `IdempotencyKey` (cabecera, `required: true`, `format: uuid`);
  - la `description` de la operación indica que una repetición con el mismo contenido devuelve la respuesta guardada sin repetir el efecto;
  - la operación declara `409` `idempotency-request-in-progress` y `422` `idempotency-key-reused`, además de `400` `validation-error` con `errors[].header = "Idempotency-Key"` si falta o no es UUID.
- No se declara `Idempotency-Key` en `GET`, en `PUT` que reemplaza el recurso completo ni en las operaciones protegidas solo con `version`.

## 5. Seguridad (ADR-015 y ADR-029)

- **Esquema:** `bearerAuth` (JWT) como `security` global del contrato.
- **Scopes:** Cada operación se protege en su adaptador con `@PreAuthorize("hasAuthority('SCOPE_smr-<api>/<resource>:<action>')")`. `<resource>` es el plural del glosario en `kebab-case` y `<action>` es `read`, `write` o una acción de negocio (`submissions:submit`). La `description` de la operación indica el scope y, si aplica, el rol (`smr-<role>`) que requiere.
- **Roles (ADR-029):** Las operaciones de usuarios se protegen por rol (`@PreAuthorize("hasRole('smr-evaluator')")`), que llega en el claim `roles` del token de M01; las de consumidores externos y entre APIs, por scope (token de Cognito). Una operación que usan ambos combina las dos condiciones con `or`. La `description` indica el rol o el scope.
- **Autorización por recurso:** Si el recurso concreto pertenece a un usuario (este evaluador tiene asignada esta evaluación), la verifica el caso de uso con los datos propios de la API, nunca consultando a otra API en cada petición. Si no le pertenece: `403` `forbidden`, o `404` cuando revelar que existe sería una fuga de información.
- **Rutas sin token:** Solo las definidas en un ADR, con `security: []` explícito en la operación y su protección alternativa en la `description`. Hoy, solo en M11 `document-management` (ADR-028): `/v1/signature-callbacks/**` (tokens de un solo uso, `404` genérico y límite de peticiones; ADR-018) y `/v1/public-documents/**` (solo documentos `PUBLIC`, `404` para los privados y límite por IP; ADR-025 §3.5), publicadas como `/document-management/v1/...` (ADR-022); y en M01 `platform-security` (ADR-029 §3.3): inicio de sesión, validación del código, renovación y recuperación de contraseña (límites por IP y por cuenta, respuesta idéntica si la cuenta no existe y alarmas; el token de renovación solo en cookie `HttpOnly`). El JWKS de M01 no se publica en el gateway.

## 6. Errores (ADR-016)

- **Formato:** Toda respuesta de error es `application/problem+json` con el esquema `ProblemDetail` de la API: `type`, `title`, `status`, `detail`, `instance`, `correlationId` y, solo en validación, `errors` con `detail` y `pointer`, `parameter` o `header`. Una copia del esquema por API (sin librerías comunes). Nunca `about:blank`.
- **Respuestas comunes:** Se declaran una vez en `components/responses` y se referencian desde cada operación, con un ejemplo cuyo `type` es `urn:smr:problem:common:<code>`:
  - `400` `validation-error` o `malformed-request`;
  - `401` `unauthenticated`, con cabecera `WWW-Authenticate`;
  - `403` `forbidden`;
  - `404` `resource-not-found`;
  - `409` `concurrency-conflict`;
  - `422` `business-rule-violation`;
  - `429` `rate-limited`, con `Retry-After`;
  - `500` `internal-error`;
  - `503` `dependency-unavailable`, con `Retry-After` cuando se conoce. Va en las operaciones que llaman a otra API o a un proveedor externo.
- **Problemas de negocio:** Cada operación declara los suyos con un ejemplo por tipo: `type` `urn:smr:problem:<api>:<code>`, con `<code>` en inglés y `kebab-case` (`contest-closed`), igual al que declara la excepción de `*-domain`. Quitar, renombrar o cambiar el estado de un tipo es un cambio incompatible.
- **Traducción:** `GlobalExceptionHandler` traduce también los errores de validación (`MethodArgumentNotValidException`, `ConstraintViolationException`) y de lectura del cuerpo. Los errores de otras APIs se traducen en la capa anti-corrupción y nunca se reenvían.

## 7. Cabeceras

- **`X-Correlation-Id`:** Se acepta en la petición (si falta, se genera) y se devuelve en toda respuesta, incluidas las de error. Se declara con la cabecera común `X-Correlation-Id`.
- **`Location`:** En toda respuesta `201`.
- **`Retry-After`:** En `429` y, cuando se conoce, en `503`.

## 8. Validación en bordes

- Usa `jakarta.validation.Valid` y las restricciones generadas desde OpenAPI (`required`, `minLength`, `maxLength`, `minimum`, `maximum`, `pattern`, `format`) en la capa REST. Las reglas de negocio invariantes pertenecen a `*-domain`.

## 9. Versionado

- La versión mayor va en la ruta (`/v1`) y en el nombre del archivo (`<api>-v1.yaml`); `info.version` sigue SemVer.
- **Compatible** (se mantiene `v1`): agregar operaciones, propiedades opcionales de entrada, propiedades de salida, valores de `enum` de salida que el consumidor tolere o tipos de problema nuevos.
- **Incompatible** (requiere `v2` en paralelo hasta retirar `v1`): quitar o renombrar rutas, propiedades o tipos de problema; volver obligatoria una propiedad; cambiar tipos, formatos o estados HTTP.

## 10. Springdoc y pruebas de contrato

- **Springdoc:** Las rutas de documentación (`/v3/api-docs`, `/swagger-ui/**`) se habilitan en `*-bootstrap` solo en perfiles no productivos.
- **`*-contract-tests`:** Verifica para cada operación sus respuestas declaradas, el esquema `ProblemDetail` de los errores (con `type` URN y `correlationId`), la exigencia de `Idempotency-Key` donde corresponde y el `401`/`403` sin token o sin scope.
