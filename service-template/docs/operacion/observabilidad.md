---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: parcial
---

# Observabilidad, resiliencia y seguridad

## Correlación

[CorrelationIdFilter.java](../../service-template-api/src/main/java/com/smr/template/api/filter/CorrelationIdFilter.java) (`@Order(HIGHEST_PRECEDENCE)`): reutiliza `X-Correlation-Id` entrante si cumple `^[A-Za-z0-9._-]{1,64}$`, si no genera un UUID; lo publica en el MDC (`correlationId`), lo devuelve en la respuesta y limpia el MDC al terminar. Al ejecutarse antes de Spring Security, también correlaciona 401/403. Prueba: [CorrelationIdFilterTest.java](../../service-template-api/src/test/java/com/smr/template/api/filter/CorrelationIdFilterTest.java).

## Logs

- Formato `ecs` (JSON estructurado) en el perfil base; legible en `dev` ([configuracion.md](configuracion.md)).
- Niveles usados: `info` en hitos del servicio (`catalogItemId` opaco), `warn` en rechazos por regla/validación/seguridad y degradación de caché, `error` en excepciones inesperadas ([GlobalExceptionHandler](../../service-template-api/src/main/java/com/smr/template/api/exception/GlobalExceptionHandler.java)). No se registran valores de campos ni PII.

## Sondas

`/service-template/actuator/health/liveness` (`livenessState`) y `/service-template/actuator/health/readiness` (`readinessState`, `db`, `redis`); expuestos `health` e `info`. `show-details` es `never` (base) y `always` en `dev`.

> **Pendiente:** `readiness` depende de `redis` aunque no se use caché (ver [configuracion.md](configuracion.md)).

## Trazabilidad distribuida

El módulo bootstrap incluye `spring-boot-starter-opentelemetry` ([pom](../../service-template-bootstrap/pom.xml)).

> **Pendiente:** No hay propiedades de OpenTelemetry/exportador en `application.yml`; confirmar con el equipo de plataforma el destino de trazas y que `traceId`/`spanId` salgan en los logs.

## Seguridad

[SecurityConfig.java](../../service-template-bootstrap/src/main/java/com/smr/template/config/SecurityConfig.java):

- Resource Server JWT (`oauth2ResourceServer.jwt`), sesión `STATELESS`, CSRF deshabilitado.
- Públicos: `/actuator/health/**`, `/actuator/info`, `/v3/api-docs/**`, `/swagger-ui.html`, `/swagger-ui/**`; todo lo demás exige autenticación. La documentación solo está activa en `dev`.
- `@EnableMethodSecurity(proxyTargetClass = true)`: los controladores implementan interfaces generadas; un proxy JDK perdería `@RestController` y MVC dejaría de registrar las rutas.
- Autorización por scopes con `@PreAuthorize` en el controlador ([endpoints.md](../api/endpoints.md)).

> **Pendiente:** Autorización por propiedad del recurso: no aplica hoy (catálogo compartido).

## Resiliencia

Existe `resilience4j-spring-boot4` como dependencia de infrastructure, pero no hay llamadas salientes ni configuración `resilience4j.*`. Protecciones vigentes: timeout de sentencia MyBatis 5 s, `connection-timeout` Hikari 3 s, pools acotados y apagado `graceful`.

> **Pendiente:** `@RateLimiter` en endpoints expuestos y política de resiliencia hacia Redis cuando se use; lo define el equipo Backend.

Reglas de referencia: [resiliencia-seguridad-operacion.md](../../../.claude/rules/resiliencia-seguridad-operacion.md).
