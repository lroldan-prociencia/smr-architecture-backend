---
paths:
  - "**/*-bootstrap/**"
---

# Reglas de Bootstrap, Virtual Threads, Pools y ArchUnit

## 1. Virtual Threads y Control de Concurrencia (Java 25 + Spring Boot 4.1)

- **Habilitación obligatoria:** Activa hilos virtuales en `application.yml` mediante `spring.threads.virtual.enabled: true` para aprovechar el rendimiento en operaciones de entrada/salida (HTTP, MyBatis, Redis).
- **Límites explícitos en pools de conexiones:** Dado que los Virtual Threads permiten miles de peticiones concurrentes, **es obligatorio** acotar explícitamente los pools de recursos en `application.yml` para evitar saturar la base de datos o Redis:
  - **HikariCP (`spring.datasource.hikari`):** Define `maximum-pool-size`, `minimum-idle` y `connection-timeout` acordes a la capacidad de la BD (nunca dejar el tamaño ilimitado ni sobredimensionado).
  - **Redis (`spring.data.redis.lettuce.pool`):** Configura `max-active`, `max-idle` y `max-wait`.
- **Mamparos (Bulkheads):** Las anotaciones `@Bulkhead` / `@TimeLimiter` se colocan en los clientes HTTP de `*-infrastructure`; sus límites (`resilience4j.bulkhead.*`, `resilience4j.timelimiter.*`) se configuran en `application.yml` de `*-bootstrap`.

## 2. Ensamblaje de Casos de Uso y Transacciones

- **Beans de aplicación:** Los servicios de `*-application` son clases Java planas; se registran como `@Bean` en `config/` (ej. `UseCaseConfig`). No agregues `@Service` ni `@ComponentScan` sobre `com.smr.template.application`.
- **Transacciones que cruzan puertos:** Si un caso de uso debe escribir en varios adaptadores dentro de una misma transacción (agregado + `outbox_events`), envuélvelo aquí con un decorador que use `TransactionTemplate`.

## 3. Gobierno de Base de Datos

- **El esquema es exclusivo del DBA:** el backend no crea ni modifica objetos de base de datos ni incluye herramientas o archivos de migración. Lo único que hace sobre el esquema es lo que documenta `/solicitud-dba`: una especificación técnica con un script propuesto, que ejecuta el DBA (ArchUnit verifica que no haya librerías de migración).

## 4. Configuración Segura y Conexión PostgreSQL (Externalizada en `backend-config/`)

- **Ubicación:** La carpeta `backend-config/` (fuera de Git) es hermana de los repositorios, en `backend/backend-config/`. `application.yml` la importa con `spring.config.import: optional:file:${BACKEND_CONFIG_DIR:../backend-config}/<servicio>.properties`, ruta relativa a la raíz del repositorio del microservicio. Al crear un servicio desde `service-template` (que vive dentro de `smr-architecture` y por eso usa `../../backend-config`), cambia ese valor por defecto a `../backend-config` en los `application*.yml` y en `tools/local-jwt/generate-local-token.sh` (`$SCRIPT_DIR/../../../backend-config`). En contenedores o CI define `BACKEND_CONFIG_DIR` con ruta absoluta.
- **Estándar `.properties` externo con fallback de entorno:** Las conexiones y secretos usan propiedades estándar de Spring Boot con respaldo de variables de entorno y `currentSchema` explícito para PostgreSQL:
  ```properties
  spring.datasource.url=${DB_URL:jdbc:postgresql://localhost:5432/postgres?currentSchema=<schema>}
  spring.datasource.username=${DB_USERNAME:<user>}
  spring.datasource.password=${DB_PASSWORD:<password>}
  ```
- **Prohibido en el repositorio:** Nunca escribas `spring.datasource.url`, `username`, `password` ni secretos de Redis/OAuth2 dentro de `src/main/resources/application*.yml`; mantén en el repositorio únicamente `driver-class-name: org.postgresql.Driver` y los parámetros acotados de pools (`hikari`, `lettuce.pool`), caché y Actuator.

## 5. Pruebas de Arquitectura (ArchUnit)

- **Ubicación:** `*-bootstrap/src/test/java/**/architecture/HexagonalArchitectureTest.java`, que analiza todo `com.smr.<servicio>` porque bootstrap tiene todos los módulos en su classpath.
- **Una regla por `@ArchTest`**, nombrada `should...` en inglés y con `allowEmptyShould(true)` mientras los paquetes estén vacíos.
- **Cuándo ampliar:** Cada antipatrón recurrente detectado en revisión (`/revision-pull-request`) se convierte en una nueva regla aquí.
- **Ejecución:** `mvn -q -o -pl <modulo-bootstrap> -am test -Dtest='*Architecture*Test' -Dsurefire.failIfNoSpecifiedTests=false`.
