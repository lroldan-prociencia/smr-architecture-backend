---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: vigente
---

# Catálogo de errores (`ProblemDetail`, RFC 9457)

Fuente: [GlobalExceptionHandler.java](../../service-template-api/src/main/java/com/smr/template/api/exception/GlobalExceptionHandler.java) (`@RestControllerAdvice` que extiende `ResponseEntityExceptionHandler`). `spring.mvc.problemdetails.enabled=true` en [application.yml](../../service-template-bootstrap/src/main/resources/application.yml). `title` y `detail` en español; sin stacktraces ni valores rechazados. Esquema `ProblemDetail` del [contrato](../../service-template-api/src/main/resources/openapi/service-template-v1.yaml).

## Excepciones de dominio

El handler decide por subtipo semántico. Las clases concretas están en [modelo.md](../dominio/modelo.md).

| Excepción | Handler | Status | `title` | `detail` |
| :-- | :-- | :-- | :-- | :-- |
| `CatalogItemNotFoundException` (`ResourceNotFoundException`) | `handleResourceNotFound` | 404 | Recurso no encontrado | Mensaje de la excepción |
| `InvalidCatalogItemException` (`BusinessRuleViolationException`) | `handleBusinessRuleViolation` | 422 | Regla de negocio no cumplida | Mensaje de la excepción |
| `InvalidParentCatalogItemException` (`BusinessRuleViolationException`) | `handleBusinessRuleViolation` | 422 | Regla de negocio no cumplida | Mensaje de la excepción |
| `CatalogItemIdConflictException` (`ConcurrencyConflictException`) | `handleConcurrencyConflict` | 409 | Conflicto de concurrencia | Mensaje de la excepción |
| Cualquier otra `DomainException` directa | `handleDomainException` | 422 | Solicitud no procesable | Mensaje de la excepción |

## Validación

| Origen | Status | `title` | `detail` | Propiedad extra |
| :-- | :-- | :-- | :-- | :-- |
| `MethodArgumentNotValidException` (cuerpo) | 400 | Solicitud inválida | Uno o más campos de la solicitud no son válidos. | `errors[]` con `field` y `message` |
| `ConstraintViolationException` (parámetros) | 400 | Solicitud inválida | Uno o más parámetros de la solicitud no son válidos. | `errors[]` con `field` y `message` |

## Seguridad y fallos técnicos

| Origen | Status | `title` | `detail` |
| :-- | :-- | :-- | :-- |
| `AccessDeniedException` (scope insuficiente) | 403 | Acceso denegado | No tiene permisos para realizar esta operación. |
| `AuthenticationException` | 401 | No autenticado | Se requiere un token de acceso válido. |
| `Exception` (inesperada, log `error`) | 500 | Error interno | Ocurrió un error inesperado. Intente nuevamente más tarde. |

El 500 está declarado en todas las operaciones del contrato (`InternalServerError`). El mensaje de la excepción y el stacktrace solo van al log; la respuesta siempre lleva el texto fijo. Pruebas: `shouldReturnInternalServerErrorProblemWhenUnexpectedFailureOccurs` y `shouldNotExposeInternalMessageWhenUnexpectedFailureOccurs` en [CatalogItemContractTest](../../service-template-contract-tests/src/test/java/com/smr/template/contract/CatalogItemContractTest.java).

## 401 No autenticado (cadena de seguridad)

Todo endpoint fuera de las rutas públicas (`/actuator/health/**`, `/actuator/info`, `/v3/api-docs/**`, `/swagger-ui*`) exige `Authorization: Bearer <jwt>` ([SecurityConfig.java](../../service-template-bootstrap/src/main/java/com/smr/template/config/SecurityConfig.java)). El token lo valida el filtro del OAuth2 Resource Server **antes** de llegar al controlador, así que este 401 no pasa por `GlobalExceptionHandler`; lo responde [ProblemDetailAuthenticationEntryPoint.java](../../service-template-bootstrap/src/main/java/com/smr/template/config/ProblemDetailAuthenticationEntryPoint.java), registrado en `SecurityConfig`:

- **Cuerpo `application/problem+json`** con el mismo texto que el handler: `{"type":"about:blank","title":"No autenticado","status":401,"detail":"Se requiere un token de acceso válido."}`. Es fijo: no revela la causa.
- La causa técnica viaja en la cabecera `WWW-Authenticate` (RFC 6750), que se conserva delegando en `BearerTokenAuthenticationEntryPoint`. Siempre incluye `resource_metadata="<host>/.well-known/oauth-protected-resource"`.
- Se registra con `log.warn` ("Solicitud sin autenticación válida"), sin datos del token.
- Sí lleva `X-Correlation-Id` ([observabilidad.md](../operacion/observabilidad.md)).

Cabeceras verificadas el 2026-12-08 con el perfil `local-jwt` sobre `GET /v1/catalog-items`:

| Causa | `WWW-Authenticate` (resumen) | Solución |
| :-- | :-- | :-- |
| Sin cabecera `Authorization` | `Bearer resource_metadata="…"` (sin `error`) | Enviar el token; en Swagger UI, pulsar **Authorize** |
| Prefijo duplicado (`Bearer Bearer eyJ…`) | `error="invalid_token", error_description="Bearer token is malformed"` | En Swagger UI pegar el token **sin** `Bearer`: la herramienta lo antepone |
| Token incompleto o mal copiado | `error="invalid_token", error_description="… Malformed token"` | Copiar la línea completa del token (tres partes separadas por `.`) |
| Token expirado | `error="invalid_token", error_description="… Jwt expired at <instante UTC>"` | Emitir uno nuevo; los tokens locales duran 15 minutos (`TOKEN_TTL_SECONDS`) |
| Firma inválida | `error="invalid_token", error_description="… Signed JWT rejected: Invalid signature"` | El token fue alterado o se firmó con otra llave. Si se regeneraron las llaves en `backend/backend-config/local-jwt/`, reiniciar la aplicación (lee `public.pem` al arrancar) |
| `exp` anterior a `iat` | `error="invalid_token", error_description="… expiresAt must be after issuedAt"` | Revisar `TOKEN_TTL_SECONDS` (debe ser positivo) |

Diagnóstico desde consola (Git Bash), mostrando solo el estado y la causa:

```bash
curl -s -i -H "Authorization: Bearer $TOKEN" "http://localhost:8080/service-template/v1/catalog-items?size=1" | grep -iE "^HTTP|www-authenticate"
```

Con los dos emisores (ADR-029 §3.4) también responden `401`: `iss` que no es ninguno de los dos emisores configurados (`Invalid issuer`), token de usuario con `aud` de otra API o sin `aud` (`The aud claim is not valid`), y `client_id` no permitido. Las causas de la tabla no se verificaron de nuevo tras el cambio a dos emisores. Fuera de `local-jwt` aplican además: el JWKS del emisor inalcanzable al validar el primer token.

El contrato declara `401` (`Unauthorized`, con la cabecera `WWW-Authenticate`) y `403` (`Forbidden`) en todas las operaciones. Pruebas: `shouldReturnProblemDetailWhenTokenIsMissing`, `shouldKeepBearerChallengeHeaderWhenTokenIsMissing`, `shouldReturnProblemDetailWhenTokenIsInvalid` y `shouldReportInvalidTokenErrorInChallengeHeaderWhenTokenIsInvalid` en [CatalogItemContractTest](../../service-template-contract-tests/src/test/java/com/smr/template/contract/CatalogItemContractTest.java).

> **Pendiente:** `error_description` expone detalles internos del decodificador (`Jwt expired at …`, `Invalid signature`); evaluar si se reduce fuera de `dev`.

## Excepciones estándar de Spring MVC

`handleExceptionInternal` traduce `title`/`detail` al español para: 400 (Solicitud inválida), 404 (Recurso no encontrado, ruta inexistente), 405 (Método no permitido), 406 (Formato no aceptable), 413 (Contenido demasiado grande), 415 (Tipo de contenido no soportado) y 503 (Servicio no disponible). Otros códigos conservan el texto por defecto de Spring.

## Observaciones

- Un código de estado desconocido en BD produce `IllegalStateException` en el adaptador y termina como 500 (ver [puertos.md](../dominio/puertos.md)).
- El 401 que emite Spring Security antes del controlador lo resuelve la cadena de seguridad del Resource Server, no este handler (ver [401 No autenticado](#401-no-autenticado-cadena-de-seguridad)); el handler solo cubre `AuthenticationException` lanzada dentro del controlador. Verificado por [CatalogItemContractTest](../../service-template-contract-tests/src/test/java/com/smr/template/contract/CatalogItemContractTest.java) (`shouldReturnUnauthorizedWhenTokenIsMissing`).
