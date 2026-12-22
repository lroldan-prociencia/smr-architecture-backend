---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: vigente
---

# Configuración

Fuentes: [application.yml](../../service-template-bootstrap/src/main/resources/application.yml), [application-dev.yml](../../service-template-bootstrap/src/main/resources/application-dev.yml) y [README.md](../../README.md). No se documentan valores de secretos.

## Origen de la configuración

`spring.config.import`: `optional:file:${BACKEND_CONFIG_DIR:../../backend-config}/service-template.properties` y `.../rabbitmq-local.properties`. La ruta por defecto es relativa a `service-template/`; en contenedores o CI se define `BACKEND_CONFIG_DIR` con ruta absoluta. Al ser `optional:`, si no resuelve el servicio arranca sin BD, Redis ni emisor OAuth2.

Claves externas (solo nombres, definidas fuera del repo): `spring.datasource.url`, `spring.datasource.username`, `spring.datasource.password`, `spring.data.redis.host`, `spring.data.redis.port`, `spring.data.redis.password`, `smr.security.jwt.users.issuer`, `smr.security.jwt.users.jwk-set-uri`, `smr.security.jwt.users.allowed-client-ids`, `smr.security.jwt.applications.issuer`, `smr.security.jwt.applications.jwk-set-uri`, `smr.security.jwt.applications.allowed-client-ids`, `spring.rabbitmq.host`, `spring.rabbitmq.port`, `spring.rabbitmq.virtual-host`, `spring.rabbitmq.username`, `spring.rabbitmq.password`; variables de respaldo `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`, `SMR_JWT_USERS_*`, `SMR_JWT_APPLICATIONS_*`, `BACKEND_CONFIG_DIR`.

## Parámetros versionados en el repo

| Clave | Valor | Propósito |
| :-- | :-- | :-- |
| `spring.threads.virtual.enabled` | `true` | Virtual Threads (ADR-002) |
| `spring.datasource.driver-class-name` | `org.postgresql.Driver` | Driver |
| `spring.datasource.hikari.*` | pool `service-template-pool`, máx. 10, mín. idle 2, `connection-timeout` 3000 ms, `max-lifetime` 1 800 000 ms | Pool acotado |
| `spring.data.redis.timeout` y `lettuce.pool.*` | 2s; `max-active` 16, `max-idle` 8, `min-idle` 0, `max-wait` 500ms | Pool Redis acotado |
| `spring.cache.type` / `spring.cache.redis.*` | `redis`; TTL 10m; sin cachear nulos | Ver [cache.md](../persistencia/cache.md) |
| `spring.rabbitmq.publisher-confirm-type` / `publisher-returns` / `connection-timeout` | `correlated` / `true` / 3s | Publicación con confirmaciones y devolución de mensajes sin ruta (ADR-010/011) |
| `smr.outbox.relay.*` | `enabled` true, `poll-interval` 1s, `batch-size` 100, `confirm-timeout` 5s, `max-attempts` 10, `initial-backoff` 1s, `max-backoff` 10m | Relay del outbox (ADR-011 §3.4); `enabled: false` lo apaga en una instancia |
| `spring.mvc.problemdetails.enabled` | `true` | RFC 9457 |
| `spring.web.error.include-stacktrace` / `include-message` | `never` | Sin fuga de detalles |
| `server.servlet.context-path` | `/${spring.application.name}` | Prefijo público de la API (ADR-022 §3.1); Actuator queda bajo él |
| `server.shutdown` | `graceful` | Apagado controlado |
| `mybatis.*` | ver [mappers.md](../persistencia/mappers.md) | MyBatis |
| `springdoc.api-docs.enabled`, `springdoc.swagger-ui.enabled` | `false` (base); `true` en `dev` | Documentación interactiva |
| `management.endpoints.web.exposure.include` | `health,info` | Actuator |
| `logging.structured.format.console` | `ecs` (base); vacío en `dev` | Logs JSON / legibles |

## Perfiles

| Perfil | Efecto |
| :-- | :-- |
| (base) | Documentación OpenAPI deshabilitada, logs ECS, detalles de salud ocultos |
| `dev` | Springdoc y Swagger UI habilitados, `health.show-details: always`, logs legibles, nivel `DEBUG` para `com.smr.template` |
| `no-redis` | Transitorio mientras Redis no exista ([application-no-redis.yml](../../service-template-bootstrap/src/main/resources/application-no-redis.yml)): `spring.cache.type: none` (cada lectura va a la BD), `management.health.redis.enabled: false` y `readiness` solo con `readinessState,db`. Se combina con `dev`: `dev,no-redis` |
| `local-jwt` | Solo desarrollo ([application-local-jwt.yml](../../service-template-bootstrap/src/main/resources/application-local-jwt.yml)): valida los JWT de los dos emisores locales (`http://localhost:9000/platform-security` y `http://localhost:9000/cognito`) con `public-key-location` = `${BACKEND_CONFIG_DIR}/local-jwt/public.pem` y deja vacío `jwk-set-uri` (cada emisor usa una sola fuente de llaves). Tokens con [generate-local-token.sh](../../tools/local-jwt/generate-local-token.sh); llave privada fuera del repositorio. Uso: `dev,no-redis,local-jwt` |

Ejecución local (tras `mvn install -DskipTests`; con `-am`, `spring-boot:run` también se ejecutaría en el POM padre y fallaría por no tener clase principal): `mvn -pl service-template-bootstrap spring-boot:run -Dspring-boot.run.profiles=dev` (sin Redis: `-Dspring-boot.run.profiles=dev,no-redis`; ver [README](../../README.md)). Imagen: [Dockerfile](../../Dockerfile).

## Pendientes

> **Pendiente:** La conexión local por defecto apunta a `localhost:5434` (contenedor `prociencia`) y se define fuera del repo en `backend/backend-config/service-template.properties`; cada entorno debe proveer sus valores.

> **Pendiente:** Redis aún no existe en el entorno. Mientras tanto se arranca con el perfil `no-redis`; al incorporar Redis, definir `REDIS_*` por entorno, dejar de usar `no-redis` y evaluar si el perfil se elimina.

> **Pendiente:** Configurar por ambiente el emisor y el JWKS interno de M01 y los de Cognito, y en Cognito los scopes `catalog-items:read`/`catalog-items:write` (ADR-029 §3.4).

> **Pendiente:** Parámetros `resilience4j.*` y `@ConfigurationProperties` con `@Validated`: no existen en el código actual (no hay clientes salientes).
