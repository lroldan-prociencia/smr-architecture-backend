# service-template

Microservicio Backend con **arquitectura hexagonal** multimódulo sobre **Java 25**, **Spring Boot 4.1**, **MyBatis**, **PostgreSQL**, **Spring Data Redis + Spring Cache** y **OpenAPI First**.

> Las reglas de arquitectura, nomenclatura y seguridad están en [`../.claude/CLAUDE.md`](../.claude/CLAUDE.md) y [`../.claude/rules/`](../.claude/rules/).

## Estructura de módulos

```
service-template/
├── service-template-api/             # Contrato OpenAPI, interfaces generadas y adaptadores REST
│   └── src/main/resources/openapi/service-template-v1.yaml
├── service-template-application/     # Casos de uso, comandos y consultas
│   └── src/main/java/com/smr/template/application/{command,query,service}
├── service-template-domain/          # Modelo de dominio puro (sin frameworks ni Lombok)
│   └── src/main/java/com/smr/template/domain/
│       ├── model/                    # Agregados, entidades y objetos de valor
│       ├── event/                    # Eventos de dominio
│       ├── port/                     # Puertos de salida (repositorios, gateways)
│       └── exception/                # Excepciones de negocio (base: DomainException)
├── service-template-infrastructure/  # MyBatis (solo DML/vistas/rutinas), Redis, clientes HTTP, mensajería
│   └── src/main/resources/mapper/    # XML de MyBatis
├── service-template-bootstrap/       # Aplicación Spring Boot, seguridad y configuración
│   ├── src/main/resources/
│   │   ├── application.yml
│   │   └── application-dev.yml
│   └── src/test/java/com/smr/template/architecture/   # Pruebas ArchUnit
├── service-template-contract-tests/  # Pruebas de contrato
├── Dockerfile
└── pom.xml
```

Dependencias permitidas: `api → application → domain` e `infrastructure → application → domain`. `bootstrap` ensambla todo.

## Base de datos

- **Sin DDL ni migraciones.** El esquema lo administra el DBA; el backend solo le entrega solicitudes con `/solicitud-dba`. El usuario de la aplicación solo tiene permisos DML (`SELECT`, `INSERT`, `UPDATE`, `DELETE`) y `EXECUTE` sobre rutinas existentes.
- Si se necesita un objeto nuevo en BD, genera la especificación con `/solicitud-dba`.

## Configuración externa

Las conexiones y secretos **no** se guardan en el repositorio. La aplicación importa `${BACKEND_CONFIG_DIR:../../backend-config}/service-template.properties`. La ruta por defecto es relativa a `service-template/` y apunta a `backend/backend-config/`, carpeta hermana del repositorio. `spring-boot:run` ya usa `service-template/` como directorio de trabajo; en Docker o CI define `BACKEND_CONFIG_DIR` con ruta absoluta. El import es `optional:`, así que si la ruta no resuelve el servicio arranca sin BD ni Redis:

```properties
spring.datasource.url=${DB_URL:jdbc:postgresql://localhost:5432/postgres?currentSchema=<schema>}
spring.datasource.username=${DB_USERNAME:<user>}
spring.datasource.password=${DB_PASSWORD:<password>}

# --- Redis (EJEMPLO: conexión local; pendiente de implementar por entorno) ---
spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}
spring.data.redis.password=${REDIS_PASSWORD:}

# --- Emisores de confianza del JWT (ADR-015 y ADR-029 §3.4; EJEMPLO local con Mock OAuth2 Server) ---
# users = M01 platform-security (token de usuario: aud y roles); el JWKS es la URL interna de M01.
smr.security.jwt.users.issuer=${SMR_JWT_USERS_ISSUER:http://localhost:9000/platform-security}
smr.security.jwt.users.jwk-set-uri=${SMR_JWT_USERS_JWK_SET_URI:http://localhost:9000/platform-security/jwks}
smr.security.jwt.users.allowed-client-ids=${SMR_JWT_USERS_ALLOWED_CLIENT_IDS:smr-local-web}
# applications = Amazon Cognito (client_credentials y scope).
smr.security.jwt.applications.issuer=${SMR_JWT_APPLICATIONS_ISSUER:http://localhost:9000/cognito}
smr.security.jwt.applications.jwk-set-uri=${SMR_JWT_APPLICATIONS_JWK_SET_URI:http://localhost:9000/cognito/jwks}
smr.security.jwt.applications.allowed-client-ids=${SMR_JWT_APPLICATIONS_ALLOWED_CLIENT_IDS:smr-local-client}
```

> **Pendiente:** Las conexiones de Redis y OAuth2 son de ejemplo y apuntan a `localhost`. Sin un Redis accesible, la sonda `readiness` (que incluye `redis`) no está disponible; sin el JWKS del emisor accesible, las solicitudes autenticadas fallan al validar el JWT (la aplicación arranca igual: el JWKS se lee con el primer token). Definir los valores reales por entorno con `REDIS_*` y `SMR_JWT_*`. Mientras Redis no exista, arrancar con el perfil `no-redis` (sin caché y `readiness` solo con la BD).

## Requisitos

- JDK 25
- Maven no hace falta instalarlo: se usa el **Maven Wrapper** (`./mvnw`, o `mvnw.cmd` en PowerShell/cmd), que descarga y fija Maven 3.9.16 (`.mvn/wrapper/maven-wrapper.properties`, con su SHA-256). La primera ejecución necesita salida a Maven Central. En Linux (CI o contenedores) hace falta `unzip`: sin él, `mvnw` baja el `.tar.gz` y falla la verificación del SHA-256, que está fijado para el `.zip`.
- Si tu repositorio local de Maven no es `~/.m2/repository`, decláralo en `~/.m2/settings.xml` (`<localRepository>`): el wrapper no lee el `settings.xml` de un Maven instalado aparte. Sin eso, los comandos con `-o` (offline) fallan por dependencias que no encuentra.

## Comandos (desde `service-template/`)

| Acción | Comando |
| :-- | :-- |
| Compilar todo | `./mvnw -q -o test-compile` |
| Compilar un módulo | `./mvnw -q -o -pl service-template-domain test-compile` |
| Regenerar fuentes OpenAPI | `./mvnw -q -o -pl service-template-api generate-sources` |
| Pruebas ArchUnit | `./mvnw -q -o -pl service-template-bootstrap -am test -Dtest='*Architecture*Test' -Dsurefire.failIfNoSpecifiedTests=false` |
| Pruebas de contrato | `./mvnw -q -o -pl service-template-contract-tests -am test` |
| Ejecutar en local | `./mvnw -pl service-template-bootstrap spring-boot:run -Dspring-boot.run.profiles=dev` |
| Ejecutar en local sin Redis | `./mvnw -pl service-template-bootstrap spring-boot:run -Dspring-boot.run.profiles=dev,no-redis` |
| Ejecutar en local con token local | `./mvnw -pl service-template-bootstrap spring-boot:run -Dspring-boot.run.profiles=dev,no-redis,local-jwt` |
| Emitir token local | `tools/local-jwt/generate-local-token.sh [user ["roles"] \| application ["scopes"]]` |
| Imagen Docker | `docker build -t service-template .` |

### Probar la API en local (Swagger UI + token local)

1. Instalar los módulos una vez (y tras cambiar código fuera de `bootstrap`): `./mvnw install -DskipTests`. Luego levantar con los perfiles locales: `./mvnw -pl service-template-bootstrap spring-boot:run -Dspring-boot.run.profiles=dev,no-redis,local-jwt`
2. Emitir un token (desde `service-template/`, en Git Bash): `tools/local-jwt/generate-local-token.sh` (usuario con el rol `smr-catalog-manager`, forma del token de M01), `tools/local-jwt/generate-local-token.sh application` (aplicación con lectura y escritura, forma del token de Cognito) o `tools/local-jwt/generate-local-token.sh application "smr-service-template/catalog-items:read"` (solo lectura). La primera ejecución genera el par de llaves en `backend/backend-config/local-jwt/` (fuera del repositorio); si la aplicación ya estaba levantada, reiniciarla.
3. Abrir http://localhost:8080/service-template/swagger-ui.html, pulsar **Authorize**, pegar el token (sin el prefijo `Bearer`) y usar **Try it out**. El contrato en JSON está en http://localhost:8080/service-template/v3/api-docs.

> **Dos emisores (ADR-029 §3.4):** cada token se valida con el emisor de su `iss` (un `iss` desconocido responde `401`). El perfil `local-jwt` es exclusivo para desarrollo: los dos emisores locales (`http://localhost:9000/platform-security` para usuarios y `http://localhost:9000/cognito` para aplicaciones) usan la misma llave pública local en lugar de un JWKS. Para los dos se exige firma `RS256`, `iss`, `exp`, `token_use=access` y un `client_id` permitido (`smr-local-web` para usuarios y `smr-local-client` para aplicaciones). El token de usuario debe traer `aud` = `smr-service-template` y nada más (otra API o sin `aud`: `401`) y da los roles de `roles`; el de aplicación da solo los scopes con prefijo `smr-service-template/`. El script emite esas formas; `TOKEN_AUDIENCE=smr-otra-api` o `TOKEN_AUDIENCE=` prueban el rechazo por audiencia y `TOKEN_USE=id` el de un *ID token*. Los tokens duran 15 minutos (`TOKEN_TTL_SECONDS`). Las operaciones de escritura modifican la base configurada.
>
> **Emisores:** fuera de `local-jwt` la aplicación no arranca sin `smr.security.jwt.users.*` y `smr.security.jwt.applications.*` (`issuer`, `jwk-set-uri` y `allowed-client-ids`) en `backend-config/service-template.properties` o en las variables `SMR_JWT_*`. La audiencia (`smr.security.jwt.audience`) es `smr-<spring.application.name>` por defecto.
>
> **¿Responde 401?** El cuerpo (`ProblemDetail`) es genérico; la causa está en la cabecera `WWW-Authenticate`. Lo más común es un token expirado (emitir otro), pegarlo con el prefijo `Bearer` en Swagger o haber regenerado las llaves sin reiniciar la aplicación. Tabla completa de causas en [docs/api/errores.md](docs/api/errores.md#401-no-autenticado-cadena-de-seguridad).
