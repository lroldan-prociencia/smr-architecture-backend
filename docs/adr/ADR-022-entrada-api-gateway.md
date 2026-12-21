# ADR-022: Entrada única por API Gateway con prefijo por API

- **Estado:** Aceptado
- **Ajustado por ADR-026 y ADR-028 (16/12/2026):** se publican también M0 `audit-monitoring` (solo la ventana de monitoreo y la política de lo auditado) y M11 `document-management`. Las rutas sin token pasan de `/platform-security/v1/signature-callbacks/**` a `/document-management/v1/signature-callbacks/**`, y se agrega `/document-management/v1/public-documents/**`.
- **Producto definido (19/12/2026):** Amazon API Gateway, variante HTTP API (§3.7).
- **Ajustado el 19/12/2026 (aprobado por Luis Roldan):** la ruta llega completa a la API, sin quitar el prefijo (§3.1), y los errores propios del gateway no usan `problem+json`, porque HTTP API no permite personalizarlos (§3.4).
- **Ajustado el 20/12/2026 (aprobado por Luis Roldan):** las rutas de usuario no llevan autorizador: el gateway solo enruta y cada API valida el token de M01. El gateway valida únicamente el token de Cognito de los consumidores externos (§3.2 y §3.7).
- **Ajustado por ADR-029 (aceptado el 21/12/2026):** la validación del token de usuario de M01 queda solo en cada API, y se publican sin token las rutas de inicio de sesión, código, renovación y recuperación de contraseña de M01 (ADR-029 §3.3 y §3.4). El JWKS de M01 no se publica.
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:** todas las APIs con contrato REST para el frontend o para consumidores externos: M01 a M09 (`*-api`, contrato OpenAPI y `*-bootstrap`). M10 `external-integrations` no se publica.
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

El frontend llama a nueve APIs (M01 a M09), y los consumidores externos (PIFC, PeruCRIS) también leen algunas. Había que decidir dos cosas:
- si cada API publica su propia URL o todas entran por una sola puerta;
- cómo sabe esa puerta a qué API va cada ruta.

Las reglas ya suponían un gateway sin haberlo decidido:
- `api-openapi.md` prohíbe datos personales en la URL porque quedan en los logs del gateway;
- ADR-018 dice que el gateway solo deja pasar sin token las rutas `/v1/signature-callbacks/**`.

Pero la regla de rutas es `/v1/<recurso>`, sin indicar a qué API pertenece el recurso. Con una sola puerta, eso obligaría a mantener la lista de recursos en el gateway.

**Qué hace SmartSIG (no replicar):**
- `gateway-server` (Spring Cloud Gateway + Eureka) reparte por prefijo con `StripPrefix=2`: `/api/convocatoria/**` → `convocatoria-api`, `/api/sig/**` → `sig-api`, y así 12 rutas. El reparto por prefijo sí se conserva.
- Su `SpringSecurityConfig` deja todas las rutas en `permitAll()`, incluida `/**`.
- Publica servicios internos como `camunda-server` (`/api/camunda/**`).
- No hay una regla sobre qué se publica: todo lo que tiene ruta queda accesible desde afuera.

Restricciones:
- Zero Trust (ADR-015): cada API valida el JWT aunque esté detrás del gateway.
- Errores con el catálogo `ProblemDetail` (ADR-016).
- Sin datos personales ni secretos en los logs.
- El producto de gateway lo elige y lo opera infraestructura, no el backend.

## 2. Opciones Evaluadas

1. **Opción A (Elegida): API Gateway sin lógica de negocio, con un prefijo por API, que se conserva hasta la API.**
   - Ventajas:
     - una sola URL para el frontend;
     - TLS, CORS, límites gruesos y tamaño máximo en un solo lugar;
     - lo interno queda oculto por omisión;
     - el gateway no cambia al agregar recursos;
     - los controladores y las rutas del contrato siguen en `/v1/...`: el prefijo es solo configuración.
   - Desventajas: la URL pública es más larga, y se agrega un componente más que operar (lo opera infraestructura).
2. **Opción B: API Gateway con una tabla de rutas por recurso** (`/v1/contests` → M02).
   - Ventajas: URL públicas cortas.
   - Desventajas: cada recurso nuevo obliga a cambiar el gateway, y dos APIs nunca pueden repetir un nombre de recurso.
3. **Opción C: acceso directo, cada API con su propia URL pública.**
   - Desventajas:
     - el frontend conoce nueve direcciones;
     - CORS, TLS y límites se configuran nueve veces;
     - no hay un punto único para decidir qué se publica.
4. **Opción D: BFF (*Backend for Frontend*) que junta varias APIs por pantalla.**
   - Desventajas: es otro servicio que mantener, y la lógica de negocio tiende a terminar ahí.
   - Se descarta al inicio. Las pantallas que juntan datos de varios módulos usan modelos de lectura (CQRS) en M09 o en el módulo dueño.

## 3. Decisión Tomada

### 3.1 Prefijo por API

- **Ruta pública:** `/<api>/v1/<recurso>`, donde `<api>` es el nombre de la API en `kebab-case`, igual al de su módulo Maven y al de su exchange (ADR-010). Ejemplos:
  - `/platform-security/v1/persons`;
  - `/contest-submission-evaluation/v1/contests`;
  - `/project-monitoring/v1/disbursement-requests`.
- **Lo que recibe la API:** la ruta completa, `/<api>/v1/<recurso>`. Ni el gateway ni el Ingress la modifican:
  - cada API declara el prefijo una sola vez, en `server.servlet.context-path: /<api>` (`*-bootstrap`). Sus `@RequestMapping` y sus pruebas siguen en `/v1/<recurso>`;
  - el Ingress elige el servicio por el primer tramo de la ruta. Si el gateway quitara el prefijo, el Ingress recibiría `/v1/...` de todas las APIs por el mismo ALB y no sabría a cuál enviarlo;
  - el gateway no debe agregar el nombre del *stage* a la ruta: HTTP API lo incluye en las integraciones privadas, salvo que se reescriba la ruta con `$request.path`;
  - `instance` del `ProblemDetail`, `Location` y la ruta de auditoría salen con el prefijo;
  - Actuator también queda bajo el prefijo: las sondas de Kubernetes usan `/<api>/actuator/health/liveness` y `/<api>/actuator/health/readiness`.
- **Contrato OpenAPI:** el contrato declara el prefijo en `servers` (`url: /<api>`), para que la documentación y los clientes generados apunten al gateway. Las rutas de `paths` siguen siendo `/v1/<recurso>` (`api-openapi.md` §2).
  - Con `interfaceOnly`, el generador no usa `servers` para las rutas que sirve la API.
  - Si una versión del generador agregara un `base-path` derivado de `servers`, se fija en vacío en `*-bootstrap`.
- **Un nombre para cada API:** no se crean alias ni abreviaturas del prefijo, porque obligarían a mantener otra lista de equivalencias.

- **Prefijo `/external` para consumidores externos:** es la única excepción a la ruta sin cambios. Entran por el mismo gateway con `/external/<api>/v1/<recurso>`, y el gateway quita solo `/external`: la API recibe `/<api>/v1/<recurso>`, igual que del frontend, sin cambiar su contrato ni su código (§3.3). Ninguna API puede llamarse `external`.

### 3.2 Responsabilidades del gateway

El gateway reparte las peticiones y aplica los controles comunes. No toma decisiones de negocio ni transforma cuerpos.

| Control | Gateway | Cada API |
| :-- | :-- | :-- |
| TLS hacia el cliente | Sí | — |
| CORS (orígenes del frontend por ambiente) | Sí, **solo aquí** | No lo configura: duplicar cabeceras hace que el navegador rechace la respuesta |
| Tamaño máximo de la petición | Límite general | Límite propio por operación (archivos) si es menor |
| Límite de peticiones | Grueso, por IP | Por usuario o por negocio con `@RateLimiter` y Redis (ADR-004): cierre de convocatoria, IA, `signature-callbacks` |
| Token JWT | Solo el de Cognito, en las rutas `/external`. En las rutas de usuario reenvía `Authorization` sin validarla | **Siempre** lo valida (ADR-015, Zero Trust) |
| Autorización (scopes, roles, recurso) | No | Sí (`@PreAuthorize` y caso de uso) |
| `X-Correlation-Id` | Lo genera si falta y lo reenvía | Lo acepta, o lo genera si falta, y lo devuelve (`api-openapi.md` §7) |

### 3.3 Qué se publica

- **Solo lo que está en el contrato OpenAPI** de M01 a M09, bajo el prefijo de su API.
- **Rutas sin token:** solo las que define un ADR. Hoy, `/platform-security/v1/signature-callbacks/**` (ADR-018).
- **No se publican:**
  - M10 `external-integrations` completa;
  - los workers de M08 (ADR-021);
  - Actuator (`/<api>/actuator/**`);
  - Springdoc (`/v3/api-docs`, `/swagger-ui/**`) en producción;
  - las operaciones marcadas como internas.
- **Operaciones internas:** las que solo usan otras APIs llevan `x-smr-internal: true` en el contrato y el scope de su cliente `client_credentials`, y el gateway no las publica. El scope es la protección real; no publicarlas es una capa adicional.
- **Llamadas entre APIs:** van por la red interna, directo a la API destino (la misma ruta `/<api>/v1/...`), nunca por el gateway público.
  - La ACL (`*-infrastructure/client/`) toma la URL base, que incluye el prefijo, de `@ConfigurationProperties`.
  - El token `client_credentials` se sigue exigiendo (ADR-015).
- **Consumidores externos** (PIFC, PeruCRIS): entran por el gateway con `client_credentials` y solo a operaciones de lectura declaradas para ellos:
  - usan el mismo gateway que el frontend, con el prefijo `/external` (por ejemplo, `/external/contest-submission-evaluation/v1/contests`). Hace falta una ruta distinta porque solo las de los externos llevan autorizador, y el frontend lee el mismo recurso con el token de M01;
  - en el gateway se registra cada operación permitida con su scope, sin un comodín que publique toda la API;
  - la API recibe la ruta sin `/external` y distingue al consumidor por el emisor y los scopes del token, nunca por la ruta;
  - un segundo gateway solo para ellos queda como opción si crecen o si seguridad pide separarlos.

### 3.4 Logs y errores del gateway

- **Logs de acceso:**
  - registran método, ruta sin parámetros de consulta, estado, duración y `X-Correlation-Id`;
  - nunca registran cuerpos, `Authorization`, cookies ni parámetros de consulta;
  - las credenciales de SIAF viajan en el cuerpo de un POST (ADR-019) y no deben quedar en ningún log.
- **Errores propios del gateway** (`401` del autorizador de `/external`, `404` de ruta desconocida, `413`, `429`, `503`, `504`):
  - HTTP API no permite personalizarlos: responde un JSON propio, por ejemplo `{"message":"Not Found"}`;
  - el frontend los distingue por el `Content-Type`: si la respuesta no es `application/problem+json`, usa solo el código HTTP y muestra un mensaje propio;
  - los errores de las APIs siguen siempre en `application/problem+json`, con el catálogo de ADR-016;
  - no se usan las páginas de error de CloudFront para cambiarlos: no cubren `401`, `413` ni `429`, y podrían reemplazar también los errores de las APIs.

### 3.5 Cabeceras reenviadas

- **`X-Forwarded-*`:** cada API las usa (`server.forward-headers-strategy: framework` en `*-bootstrap`) para que `instance` del `ProblemDetail`, la cabecera `Location` y las URL que arma el backend salgan con el dominio público.
- **Tráfico que no venga del gateway:** las APIs no deben recibirlo desde afuera (red privada, ver §4).
- **URL públicas que arma el backend:** salen de `@ConfigurationProperties` (`smr.public-base-url`), nunca de la petición. Por ejemplo, las de FIRMA PERÚ (ADR-018).

### 3.6 Fuera de esta decisión

- **El producto concreto del gateway:** lo decide y lo opera infraestructura. Ya está definido (§3.7).
- **El dominio público por ambiente.**

### 3.7 Producto: Amazon API Gateway, variante HTTP API

El producto lo definieron el arquitecto y Fernando, responsable de infraestructura: **Amazon API Gateway en su variante HTTP API**, detrás de CloudFront con WAF y conectado a la red privada por VPC Link, un ALB interno y el Ingress de EKS.

- **Validación del token**, sin Lambda, según el tipo de ruta (motivo y alternativas en ADR-029 §3.4):
  - rutas de usuario: sin autorizador en el gateway. La API valida firma, emisor, vencimiento, audiencia y roles;
  - rutas de consumidores externos, bajo el prefijo `/external` (§3.3): autorizador JWT con el emisor de Cognito y el scope de la operación. La API lo vuelve a validar;
  - el JWKS de M01 no se publica: las APIs lo leen por la red interna.
- **No cambia §3.2:** cada API valida siempre el JWT y la autorización. En las rutas de usuario es la única validación, así que ninguna API se publica sin sus pruebas de seguridad (ADR-029 §4).
- **Límites del producto que condicionan a las APIs:**
  - 30 segundos como máximo por petición: lo que tarde más se resuelve de forma asíncrona (`202` y consulta del estado);
  - 10 MB por petición: los archivos van directo a S3 con URL prefirmada (ADR-025);
  - sin límite por cliente: el límite por IP va en WAF y el de cada usuario o consumidor, en cada API.
- **RabbitMQ no se registra en el gateway:** queda en la red interna (ADR-010).
- **Confirmado por infraestructura (Fernando, registrado el 21/12/2026):** la ruta llega sin el nombre del *stage*, el gateway quita `/external` al reescribir la ruta de la integración y el Ingress reparte por prefijo sin modificarla (§3.1). Lo comprueban las pruebas del gateway.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - una sola URL pública por ambiente;
  - lo interno queda oculto por omisión (M10, workers de M08, Actuator);
  - los controles de borde están en un solo lugar;
  - el gateway no cambia al agregar recursos;
  - no se repiten los problemas de SmartSIG: todo abierto y servicios internos publicados.
- **Riesgos / Compensaciones:**
  - El gateway no es una barrera de seguridad suficiente por sí solo. Cada API sigue validando el JWT y la autorización; nunca se confía en una cabecera puesta por el gateway para identificar al usuario.
  - Las APIs deben quedar en una red privada, alcanzables solo desde el gateway y desde las otras APIs; esto lo configura infraestructura.
  - Hay dos niveles de límites de peticiones. Hay que documentar cuál aplica en cada caso para no bloquear dos veces al mismo cliente legítimo.
  - Agregar o renombrar una API cambia su prefijo público. Es un cambio incompatible para el frontend y se coordina como tal.
- **Verificación:**
  - **Contrato:** `servers` con `url: /<api>` en cada `<api>-v1.yaml`, y las operaciones internas con `x-smr-internal: true`; se revisa con `/analisis-impacto-contrato`.
  - **`*-contract-tests`:** los controladores responden en `/v1/...` y la API no tiene configuración de CORS.
  - **Pruebas de integración del gateway** por ambiente (las prepara infraestructura con los requisitos del backend):
    - una ruta con prefijo llega completa a su API;
    - una ruta bajo `/external` llega a su API sin ese tramo, rechaza el token de M01 con `401` y solo existe para las operaciones declaradas;
    - `/<api>/actuator/**`, M10 y las operaciones internas responden `404`;
    - una ruta de usuario sin token responde el `401` de la API en `problem+json`;
    - el JWKS de M01 responde `404` desde internet;
    - los errores de las APIs llegan al cliente sin cambios, en `problem+json`.
  - **Reglas:** `api-openapi.md` §2 y §5, y `resiliencia-seguridad-operacion.md` §1 a §3.
