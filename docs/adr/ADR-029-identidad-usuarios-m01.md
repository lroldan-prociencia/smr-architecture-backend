# ADR-029: Usuarios, credenciales, segundo factor, roles y menús en M01; Cognito solo para aplicaciones

- **Estado:** Aceptado (21/12/2026, Luis Roldan). Óscar aprobó las decisiones de la reunión del 17/12/2026 (§3.1). Infraestructura (Fernando) aprobó el 21/12/2026 la propuesta del gateway: rutas de usuario sin autorizador, validación del token de M01 en cada API con la clave en un Secret de EKS, prefijo `/external` y ruta completa (§3.3 y §3.4). Quedan abiertos, sin cambiar la decisión: con infraestructura, §3.7 y los puntos de §4; con PROCIENCIA, la lista de roles y el criterio de usuarios activos; y §3.9 (CTI Vitae), que sigue propuesto hasta que se acepte por escrito su riesgo residual. Ajusta ADR-015, ADR-017, ADR-022, ADR-024, ADR-026 y ADR-028, y resuelve las decisiones pendientes «Roles, permisos y menús de M01», «Alta de usuarios y sincronización con Cognito» y «Multientidad» de `adr-resumen.md`.
- **Fecha:** 2026-12-17
- **Contexto / Módulo afectado:** M01 `platform-security` (módulo `access`); todas las APIs (`*-bootstrap`: validación del token; `*-api`: `@PreAuthorize`); gateway (ADR-022); auditoría (ADR-024 y ADR-026); migración de usuarios (ADR-020).
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

ADR-015 puso la identidad de las personas en Amazon Cognito:
- Cognito autentica a cada usuario y emite su token;
- los roles viajan como grupos `smr-<role>` (`cognito:groups`);
- M01 no emite tokens y copia la pertenencia a grupos en Cognito.

Antes de pedir al DBA el esquema `ssg_security` quedaba por definir dónde viven los roles, los permisos y los menús. El 17/12/2026 hubo una reunión para decidirlo con:
- Óscar Camacho (aprueba);
- Fernando Ticona (infraestructura);
- Oswaldo Ríos (DBA);
- Juan Collantes y Betto Villanueva (backend);
- Luis Roldán.

Fuente: transcripción «Coordinación: Auditoría / Log - 2026_12_17» (notas de Gemini).

En la reunión, infraestructura explicó cómo usará Cognito:
- Cognito valida el acceso **de las aplicaciones**: cada interfaz de SMR se registra como aplicación, y también los consumidores externos de las APIs.
- Los usuarios del negocio **no se registran en Cognito**, por dos motivos:
  - Cognito cobra por usuario gestionado, y SMR tiene miles de postulantes, evaluadores y responsables técnicos;
  - SMR ya tiene su propia estructura de usuarios, roles y permisos, distinta del modelo estándar de Cognito.
- La contraseña, los roles y los perfiles de cada usuario se validan en el microservicio, como hoy en SmartSIG.
- La alternativa de que Cognito lo valide todo necesita una Lambda que consulte a un servicio de SMR en cada inicio de sesión. Esa Lambda tiene costo, y la plataforma no tendrá Lambda (infraestructura, 16/12/2026). Se descartó.

Oswaldo (DBA) había planteado administrar todo en Cognito (usuarios, grupos y MFA por grupo). Retiró la propuesta tras la aclaración: los usuarios del negocio tendrán sus credenciales en la base de datos.

Esto contradice ADR-015 §3.2 a §3.4 (grupos de Cognito, M01 sin emitir tokens) y ADR-017 §1 y §3.1 (emisión fuera de M01).

Problema de SmartSIG que no se debe repetir: un token sirve para todos los microservicios (`oauth-server/.../OAuthTokenController.java`, `gateway-server/.../AuthenticationManagerJwt.java`):
- se firma con HS256, una clave simétrica que está en la configuración común que leen todos los servicios: cualquiera que tenga esa configuración puede crear tokens válidos, no solo validarlos;
- el token no lleva audiencia (`aud`) y todos los usuarios reciben el mismo `scope` (`read`, `write`);
- el token de renovación es otro JWT firmado con la misma clave.

Restricciones que siguen vigentes:
- Cada API valida el token en cada petición sin consultar a M01 (Zero Trust, ADR-015 §3.3).
- El estudio PUCP pide autorización en el servidor («no basta el control de interfaz») y segundo factor de autenticación.
- No hay Lambda (16/12/2026).
- Los datos personales tienen un solo escritor, M01 (ADR-017).
- La auditoría de sesiones es obligatoria (art. 46 del D.S. 016-2024-JUS, ADR-024).
- Un token solo debe servir en la API para la que se emitió: robado de una API, de un log o del navegador, no debe abrir las demás.

## 2. Opciones Evaluadas

1. **Cognito para aplicaciones; usuarios, credenciales, segundo factor, roles y menús en M01 (Elegida en la reunión).**
   - Ventajas:
     - sin costo por usuario en Cognito;
     - el modelo de roles es el del negocio;
     - el segundo factor reutiliza la lógica ya probada en SmartSIG;
     - el mismo emisor de usuarios corre en todos los ambientes.
   - Desventajas:
     - M01 vuelve a autenticar y emitir el token del usuario: es código de seguridad propio, el riesgo que ADR-015 quería evitar (§4);
     - M01 pasa a ser crítico para iniciar sesión, aunque no para cada petición.
2. **Todo en Cognito: usuarios, grupos y MFA por grupo (propuesta de Oswaldo; base de ADR-015).**
   - Descartada en la reunión:
     - costo por usuario;
     - los roles y menús del negocio no encajan en grupos;
     - para enriquecer el token haría falta una Lambda.
3. **Cognito con Lambda que consulte a M01 los roles y permisos en cada inicio de sesión.**
   - Descartada: tiene costo por invocación y no hay Lambda en la plataforma.
4. **M01 emite todos los tokens, de usuarios y de aplicaciones (`client_credentials` y PIFC), sin Cognito.**
   - Ventajas: un solo emisor en cada API y sin costo de Cognito.
   - Descartada:
     - contradice el acuerdo n.º 1 con infraestructura (§3.1);
     - M01 pasaría a ser crítico también para las llamadas entre APIs y para los consumidores externos, aunque esos tokens se reutilizan hasta vencer;
     - suma código de seguridad propio (registro de clientes, secretos, rotación) sin resolver nada que Cognito no resuelva ya para las aplicaciones.
   - Se reevalúa si Cognito deja de estar disponible: el servidor de autorización de M01 (§3.3) ya trae `client_credentials`, así que el cambio no exige rehacer M01.

## 3. Decisión Tomada

### 3.1 Acuerdos de la reunión

| # | Tema | Acuerdo |
| :-- | :-- | :-- |
| 1 | Papel de Cognito | Solo autentica **aplicaciones**: la aplicación de SMR y los consumidores externos de las APIs (por ejemplo PIFC). Estos consumidores son «usuarios externos, no del negocio» que se registran en Cognito con permiso para algunos servicios. Los usuarios del negocio no se registran en Cognito |
| 2 | Usuarios y credenciales | Viven en M01 (`ssg_security`): registro de usuarios, contraseña, roles y registro de accesos, «como se maneja en SmartSIG, pero en esta plataforma». La contraseña la valida M01 |
| 3 | Segundo factor | Se mantiene el de SmartSIG: un código enviado al correo del usuario, con la opción de marcar el equipo como confiable para no pedir el código durante un plazo. Plazo inicial: 15 días, como SmartSIG (decidido el 21/12/2026; configurable, §3.5). Fernando recomienda reutilizarlo para acelerar la entrega. Un proveedor externo de MFA (Microsoft, Google Authenticator) queda para después |
| 4 | Permisos por acción (botones) | **No** en la primera versión: los permisos son por rol y opción de menú. Se evalúa en otra etapa si aparece la necesidad |
| 5 | Menús | Se definen en M01 por rol. El frontend los lee de la API de M01 |
| 6 | Menú asignado directo al usuario (`user_menu`) | **Se elimina.** El acceso sale solo de los roles; si alguien necesita algo distinto, se crea un rol. Un usuario puede tener varios roles |
| 7 | Número de aplicaciones | **Una sola**, SMR. Los menús de SIG, SMARTSIG y PGSIGG-FONDECYT son históricos y no se trasladan |
| 8 | Lista de roles | Se parte de los 10 roles del estudio PUCP y se ajusta durante el desarrollo. **Los 234 roles de SmartSIG no se migran ni se hace tabla de equivalencias**: los esquemas y las opciones cambian |
| 9 | Alcance del rol y multientidad | SMR atiende **solo a PROCIENCIA**: los roles son globales, sin entidad. La parte de SmartSIG con información de otras entidades no se sigue desarrollando: la multientidad va al portal interinstitucional (PIFC), que solo consume información. El alcance por expediente lo resuelve cada módulo con sus datos (ADR-015 §3.3) |
| 10 | Usuarios migrados | La carga de usuarios es parte de la migración. Las cifras de la base no son fiables: se crean usuarios `DINA` por cada visita a la postulación y muchos entraron una sola vez. Se migran los usuarios **activos**, que son estos grupos: responsables técnicos de proyectos vigentes, evaluadores, panelistas y personal de PROCIENCIA. El criterio exacto se define con consultas a la base y se aplica al corte |

### 3.2 Modelo de `access` en M01

> **Ajustado el 22/12/2026 (base v1.1.0 del DBA, ADR-030 §5 punto 12):** se adoptan los nombres de la base, que decide el DBA. Una persona puede tener varios usuarios, uno por tipo de cuenta. `application` existe y tiene una sola fila. Las contraseñas se guardan sin prefijo.

- **`User`** (tabla `app_user`):
  - enlazado a `Person`. Una persona puede tener varios usuarios, uno por tipo de cuenta (`account_type`: `STAFF`, `PROJECT_LEAD`, `APPLICANT`, `EXTERNAL`). Se ingresa con tipo, prefijo y usuario (`login_hash`);
  - con estado `PENDING_ACTIVATION`, `ACTIVE`, `LOCKED` o `DISABLED`;
  - guarda el hash de la contraseña (`user_credential`, Argon2id sin prefijo) y los datos del segundo factor (§3.5);
  - su identificador opaco (`userId`, el `public_id`) es el `sub` del token. Una misma persona puede tener más de un `sub`.
- **`Role`:**
  - catálogo de roles de SMR, con código `smr-<role>` en inglés y `kebab-case` (ADR-015 §3.3);
  - un usuario tiene varios roles (`user_role`).
- **`MenuItem`:**
  - árbol de opciones de una sola aplicación: código, nombre, ruta del frontend, orden, padre y estado (`menu_item`);
  - `role_menu_item` dice qué opciones ve cada rol.
- **Una sola aplicación:** la base trae la tabla `application`, y `menu_item` y `user_session` apuntan a ella. SMR usa una sola fila.
- **Lo que no se crea:**
  - menú asignado directo al usuario;
  - permisos por acción (`permission`, `role_permission` y `v_user_permission` quedan sin uso);
  - entidad en el rol. La base pone `entity_id` en `role`, pero SMR usa una sola entidad (ADR-030 §3.6).
- **Por revisar en el camino (ADR-030 §5 punto 12):**
  - `data_scope_code`, `org_unit_id` y la vigencia de `user_role`;
  - las cuentas `STAFF` sin persona que admite la base.
- **El menú solo muestra; no autoriza.** Cada API autoriza en el servidor con el rol del token (§3.4). Que una opción no esté en el menú no protege nada.
- **Auditoría de cambios:** son agregados auditados obligatorios y cada cambio va a M0 como `DATA_CHANGE` por el outbox (ADR-026):
  - `User`: sin el hash de la contraseña ni el código, que son secretos;
  - `user_role`;
  - `Role`;
  - `role_menu_item`.

### 3.3 Token del usuario: lo emite M01

**Confirmado el 19/12/2026 (Luis Roldan):** M01 autentica a los usuarios y emite su token (JWT con `RS256`).

**Cambiado el 20/12/2026 (Luis Roldan, tras la revisión de Fernando):** el gateway ya no valida el token del usuario. En las rutas de usuario solo enruta, y cada microservicio valida el token completo y los roles (§3.4).

Si la contraseña y el segundo factor los valida M01, el token de sesión del usuario solo puede emitirlo M01. Por eso, en este punto, este ADR reemplaza a ADR-015 §3.4 («M01 no emite tokens»).

- **Token de acceso:**
  - JWT firmado con clave asimétrica, `RS256`, con `kid`. No se usa una llave compartida (HS256): cualquier API que la tuviera podría crear tokens;
  - la clave privada la tiene solo M01: en local, en su archivo de `backend-config` (ADR-007), nunca en Git; en EKS la reemplaza un Secret, distinto por ambiente (recomendación de Fernando). Se rota;
  - M01 expone la clave pública en un JWKS solo por la **red interna**; las APIs la leen de ahí y la guardan en caché. Ni el JWKS ni el documento de descubrimiento se publican en el gateway (§3.4);
  - vida corta (propuesta: 15 minutos).
- **Claims del token de acceso:**
  - `iss` (emisor de M01);
  - `aud` (**una sola API**, `smr-<api>`; ver «Audiencia por API» en esta sección);
  - `sub` (`userId`);
  - `exp`;
  - `token_use=access`;
  - `client_id` (aplicación de SMR);
  - `roles` (lista `smr-<role>`);
  - `sid` (sesión).
- **Lo que no va en el token:**
  - datos personales;
  - menú;
  - entidad.
- **Sesión y renovación:**
  - el token de renovación es opaco, de un solo uso y rotativo, con la forma `<sid>.<secreto aleatorio>`; se guarda solo el SHA-256 del secreto vigente en `user_session.session_token_hash` (se reemplaza en cada renovación), y viaja al navegador en una cookie `HttpOnly` (§3.8, R4). El `sid` es el `public_id` de la sesión: M01 busca la sesión por él y, si el hash no coincide, es un token ya rotado y revoca la sesión;
  - la sesión vence por inactividad a los **30 minutos** sin renovar y, en todo caso, a las **8 horas** de iniciada, aunque se siga usando (decidido por Luis Roldan el 21/12/2026: se mantienen los valores que configuró el DBA, en lugar de los 2 h y 14 h fijados antes ese día; SmartSIG usa 30 días sin cierre por inactividad). Al vencer se pide de nuevo la contraseña; el código solo si el equipo no es confiable. Ambos plazos van en `account_type` de `ssg_security` (`session_idle_minutes` = 30 y `session_max_minutes` = 480 en todos los tipos de cuenta), no en `@ConfigurationProperties`: la base es la única fuente y permite plazos por tipo de cuenta si la política cambia (ajustado el 21/12/2026, ADR-030 §5);
  - solo M01 comprueba la sesión, y solo al renovar: con la hora de la base de datos verifica `ended_at`, `expires_at` (inicio + máximo) y `last_seen_at` (última renovación) contra los plazos de `account_type`, y actualiza `last_seen_at` y el hash. Las demás APIs no consultan la sesión en cada petición (no tienen acceso a `ssg_security`): un cierre de sesión se nota en ellas como máximo en la vida del token de acceso (15 min);
  - el usuario ve sus sesiones y equipos confiables y puede cerrarlos, como en «Mi cuenta» de SmartSIG;
  - cerrar sesión, desactivar al usuario o cambiar su contraseña revoca sus sesiones;
  - un cambio de roles se nota al renovar el token, como máximo en la vida del token de acceso.
- **Cómo usa M01 la base del DBA** (revisado el 21/12/2026 contra la base `smartsig-db_v1.0.0` levantada en local):
  - **Los procedimientos de sesión son solo ejemplos.** `fn_get_login`, `pr_register_login_failure`, `pr_open_session` y `pr_close_session` se instalan solo en Docker (`db/dev/V9.2.0`), no en QA ni en producción. M01 no los llama: copia su lógica en sus mappers de MyBatis como DML. Mantiene el patrón del DBA: el cambio y la entrada `SESSION` en `audit_outbox` van en la misma transacción, y un intento fallido va en una transacción propia.
  - **La renovación la escribe M01 por completo.** El DBA no entrega procedimiento ni consulta para rotar el token. En una sola transacción, M01:
    1. busca la sesión por `sid` (`public_id`) con `FOR UPDATE`;
    2. compara el SHA-256 del secreto con `session_token_hash`;
    3. comprueba `ended_at`, `expires_at` y la inactividad (`last_seen_at` contra `account_type.session_idle_minutes`), con la hora de la base;
    4. reemplaza `session_token_hash` y actualiza `last_seen_at`.

    Si el hash no coincide, es un reúso: M01 cierra la sesión con `end_reason_code` = `REFRESH_REUSE` y registra `SESSION_CLOSED`. Ese valor del `CHECK` está pedido al DBA (ADR-030 §5, punto 5). Una renovación correcta no escribe en `audit_outbox`; va al logger `AUDIT` (§3.7).
  - **`details` del `LOGIN`.** La vista `ssg_audit.v_login_log` lee de `details` las claves `session`, `user_agent` y `application`, pero el ejemplo del DBA solo llena `session`. M01 llena las tres; si no, la bitácora muestra vacíos el navegador y la aplicación. La IP no hace falta en `details`: `audit_outbox.client_ip` la toma de `app.client_ip`.
  - **Contexto antes de leer `user_session`.** La tabla tiene RLS por `entity_id`. Al renovar todavía no se sabe quién es el usuario, así que M01 llama a `util.set_context` solo con la entidad (`smr.entity-id`) antes de buscar la sesión. Sin contexto, la consulta no ve ninguna fila y la renovación fallaría como si la sesión no existiera.
- **Audiencia por API (un token por microservicio):**
  - cada token de acceso de usuario lleva en `aud` **una sola** API (`smr-<api>`, con el nombre de la API de ADR-022: `smr-contest-submission-evaluation`, `smr-platform-security`, etc.). No hay tokens con varias audiencias ni sin audiencia;
  - el frontend pide a M01 los tokens de las APIs que va a usar, indicando cada API como *resource indicator* (RFC 8707). Al validar el código del segundo factor y en cada renovación, una sola llamada recibe la lista de APIs y devuelve un token por API, y el token de renovación rota una vez por llamada. Si más tarde el frontend necesita otra API, la pide con una renovación. El frontend hace una sola renovación a la vez, para no gastar dos veces el mismo token de renovación;
  - M01 solo emite tokens para las APIs publicadas a los usuarios en el gateway (lista en `@ConfigurationProperties`); una API desconocida se rechaza con `400`. M10 y los workers de M08 nunca reciben tokens de usuario;
  - el token lleva todos los roles del usuario: M01 no mantiene qué roles usa cada API. La separación la da la audiencia, y cada API autoriza con sus propios roles (§3.4);
  - el token de renovación es el único que sirve para todas las APIs, y solo ante M01: nunca sale hacia otra API;
  - **entre APIs nunca se reenvía el token del usuario.** La API que llama usa su propio token `client_credentials` de Cognito con el scope de la API destino (ADR-015 §3.5) y manda al usuario como `onBehalfOf`. Un token de usuario reenviado falla en la API destino porque su `aud` no coincide, y eso es lo que se busca;
  - los tokens de aplicación de Cognito no llevan `aud` (Cognito no lo emite). Para ellos la audiencia es el prefijo del scope `smr-<api>/`: cada API acepta solo los scopes de su propio prefijo y los `client_id` de su lista, y Cognito da a cada aplicación solo los scopes de las APIs que puede usar.
- **Alternativas de audiencia descartadas:**
  - un solo token con todas las APIs en `aud`: equivale a no tener audiencia, como en SmartSIG;
  - que el gateway canjee un token de sesión por un token de cada API (*token exchange*, RFC 8693): mete lógica de emisión en el gateway (contra ADR-022) y depende del producto que elija infraestructura;
  - quitar del token los roles que la API no usa: obliga a M01 a mantener un mapa de roles por API, y la audiencia ya cierra el riesgo.
- **Implementación: servidor de autorización de Spring, no un emisor hecho a mano.** SmartSIG emite sus tokens con un controlador propio (`OAuthTokenController`) y una clave compartida. M01 es un servidor OAuth propio, pero armado con `spring-security-oauth2-authorization-server`, que desde Spring Security 7 es un módulo de Spring Security (versión del BOM que trae Spring Boot 4.1: 7.1.3; aún no está en el repositorio Maven local y hay que descargarlo antes de compilar sin conexión).
  - **Lo que se toma de él:**
    - claves y JWKS: `JWKSource` con `kid` y varias claves a la vez para rotar, y el endpoint del JWKS, accesible solo por la red interna;
    - emisión: `JwtGenerator` con un `OAuth2TokenCustomizer` que agrega `aud`, `roles`, `sid` y `token_use`, firmado por `NimbusJwtEncoder`;
    - token de renovación opaco, rotado en cada uso (`reuseRefreshTokens(false)`), y revocación (RFC 7009).
  - **Lo propio de SMR**, sobre esos componentes:
    - el inicio de sesión con contraseña y código y la renovación con varias audiencias son endpoints del contrato OpenAPI de M01 (ADR-005). OAuth 2.1 quitó el flujo de contraseña, la aplicación web no tiene página de inicio de sesión servida por M01 (el backend no genera frontend) y el endpoint de token estándar entrega un solo token por llamada. Por eso el endpoint de token estándar no se publica a los usuarios;
    - la persistencia: no se usan `JdbcOAuth2AuthorizationService` ni sus tablas (`oauth2_authorization`, `oauth2_registered_client`). Un `OAuth2AuthorizationService` propio guarda las sesiones con MyBatis en `user_session`, y los clientes se declaran en configuración (`InMemoryRegisteredClientRepository`): solo la aplicación web, como cliente público;
    - `client_credentials` no se habilita en M01: las aplicaciones siguen en Cognito (opción 4 de §2, descartada).
  - **Contraseñas:** `Argon2PasswordEncoder` (o `BCrypt` si infraestructura lo prefiere por costo de CPU) dentro de un `DelegatingPasswordEncoder`.
  - **Sin criptografía hecha a mano.**
  - **Dónde vive:** en `platform-security-infrastructure`, detrás de puertos (`TokenIssuer`, `PasswordHasher`); la cadena de filtros del servidor de autorización se arma en `platform-security-bootstrap/config/`.
  - **Diferencias con SmartSIG:** cada API recibe solo la clave pública, así que no puede crear tokens; cada token lleva su `aud`; ninguna API comparte la clave de M01.
- **Rutas sin JWT en M01:** inicio de sesión, validación del código, renovación, recuperación de contraseña y JWKS (este último solo por la red interna, sin publicarlo en el gateway). Esto ajusta ADR-028, que dejaba a M01 sin rutas sin JWT. Estas rutas tienen:
  - límite por IP y por cuenta;
  - bloqueo tras intentos fallidos;
  - respuesta genérica que no revela si la cuenta existe;
  - el resto de las medidas de R2 en §3.8.

### 3.4 Validación en las APIs y en el gateway

- **Dos emisores de confianza en cada API:**
  - M01 para los usuarios;
  - Cognito para las aplicaciones y los consumidores externos (`client_credentials`, ADR-015 §3.5).
- **Resolución del emisor:** se elige por `iss` con `JwtIssuerAuthenticationManagerResolver`, en `*-bootstrap/config/`. Para los dos se valida `exp`, `token_use=access` y `client_id` permitido.
- **Audiencia:**
  - token de M01: `iss` debe ser el emisor de M01 y `aud` debe ser exactamente la audiencia de la API (`smr-<api>`, en `@ConfigurationProperties` validadas). Si es de otra API o no tiene `aud`, `401`. Se valida con un `JwtClaimValidator` sobre `aud` agregado a los validadores del decodificador de M01;
  - token de Cognito: se aceptan solo los scopes con el prefijo `smr-<api>/` de la propia API; un token de aplicación válido pero sin scopes de esta API, `403`.
- **Autoridades:**
  - `roles` → `ROLE_smr-<role>` (reemplaza a `cognito:groups`);
  - `scope` → `SCOPE_smr-<api>/<resource>:<action>`, solo en tokens de aplicación.
- **Autorización:**
  - las operaciones de usuarios se protegen por rol: `@PreAuthorize("hasRole('smr-evaluator')")`;
  - las de consumidores externos y entre APIs, por scope;
  - la autorización sobre un recurso concreto sigue en cada API con sus datos;
  - ninguna API consulta a M01 por petición.
- **Clave pública de M01 en cada API:**
  - se lee de la URL interna del JWKS (`@ConfigurationProperties`, configurada aparte de `iss`) y se guarda en caché; así la API arranca aunque M01 no esté disponible;
  - el `iss` es la URL pública fija de M01 por ambiente. Es solo un identificador: nadie la consulta para obtener claves;
  - al rotar, la clave nueva se publica en el JWKS antes de firmar con ella, y la anterior sigue hasta que venza su último token.
- **Única barrera para los usuarios:** como el gateway no valida su token, en cada API es obligatorio:
  - negar por defecto (`anyRequest().authenticated()`), con una lista explícita de rutas públicas definidas por un ADR;
  - tener las pruebas de seguridad de §4 antes de publicar la API en el gateway;
  - no confiar nunca en que «el gateway ya validó».
- **Gateway (ADR-022):**
  - la aplicación web de SMR es un cliente público: no puede guardar un secreto, así que no puede pedir un token `client_credentials` de Cognito desde el navegador;
  - por eso la capa de «credencial de la aplicación en Cognito» que planteó infraestructura protege a las aplicaciones con servidor (PIFC y otros consumidores externos), no a la aplicación web: en el navegador, su clave la puede leer cualquier usuario;
  - **rutas de usuario: sin autorizador** (decidido el 20/12/2026). El gateway reenvía `Authorization` sin revisarla y la API responde `401` o `403` con su `ProblemDetail`;
  - **rutas de consumidores externos: el gateway valida el token de Cognito** y su scope, y la API lo vuelve a validar;
  - motivo: el autorizador JWT de HTTP API solo obtiene la clave pública descargándola de la URL del emisor, que debería ser accesible desde internet. Publicarla desde M01 obligaba a exceptuar esa lectura en el WAF, lo que choca con las reglas de infraestructura;
  - alternativas descartadas: publicar la clave en S3 (requiere lectura pública en un bucket o una distribución de CloudFront aparte, y no se encontró una prueba publicada con HTTP API) y una llave compartida HS256 (el autorizador solo acepta RSA, y toda API que la tenga podría crear tokens);
  - las rutas de inicio de sesión de M01 se publican sin token;
  - **producto: Amazon API Gateway, variante HTTP API**, definida por el arquitecto y por Fernando (infraestructura). Va detrás de CloudFront con WAF. Configuración que propuso el backend, aprobada por Fernando el 21/12/2026:
    - rutas de consumidores externos: autorizador JWT con emisor Cognito, con los `client_id` permitidos como audiencia (Cognito no emite `aud`) y el scope exigido en la ruta;
    - los externos entran por el mismo gateway con el prefijo `/external` (`/external/<api>/v1/...`), porque el frontend y ellos leen algunos recursos iguales (por ejemplo, las convocatorias de M02) y solo sus rutas llevan autorizador. Se registran solo las operaciones que ellos usan. El gateway quita `/external` y la API recibe su ruta de siempre (ADR-022 §3.1 y §3.3). Un segundo gateway no es necesario; queda como opción si los externos crecen o seguridad pide separarlos;
    - el prefijo `/external` no es una barrera de seguridad: una aplicación con token de Cognito podría llamar a la ruta de usuario sin el prefijo. La API la limita por emisor y scope: las operaciones de usuario exigen un rol, que un token de aplicación no tiene;
    - cuota de 10 autorizadores por HTTP API: alcanza, porque solo se usa el de Cognito;
    - HTTP API no limita por cliente: el límite por IP va en WAF, y el de cada usuario o consumidor, en cada API (ADR-022);
    - fuente: documentación de AWS, *Control access to HTTP APIs with JWT authorizers* y *Choose between REST APIs and HTTP APIs* (consultada el 19/12/2026);
  - lo que buscaba la segunda capa (que solo la aplicación de SMR use las APIs) se cubre con CORS limitado a sus dominios, límite por IP y WAF (§3.8, R1).
- **Desarrollo y pruebas:**
  - el emisor de usuarios de M01 corre igual en todos los ambientes, con su propia clave por ambiente;
  - para las APIs sin M01 sigue el perfil `local-jwt`, que ahora emite `roles` en lugar de `cognito:groups`;
  - los tokens de aplicación siguen con *Mock OAuth2 Server* (ADR-015 §3.1).

### 3.5 Segundo factor por correo y equipo confiable

Se reproduce la lógica de SmartSIG (`user_auth.codigo_verificacion_login`, `user_dispositivo_seguro`, `SesionSeguridad`) con los estándares de SMR.

- **Código:**
  - 6 dígitos con `SecureRandom`;
  - vence a los 15 minutos;
  - se bloquea a los 5 intentos fallidos;
  - se guarda solo su hash y se borra al validarlo;
  - el hash es un HMAC-SHA256 con la clave HMAC de M01 (la misma de `login_hash`, ADR-030 §5 punto 9), no un SHA-256 simple: 6 dígitos son solo un millón de valores, y quien lea la tabla revertiría un SHA-256 probándolos todos en segundos. La base solo guarda los bytes; el cálculo y la comparación los hace M01, en tiempo constante (decidido por Luis Roldan el 21/12/2026);
  - lo envía `notification` de M01 con una `MessageTemplate`;
  - el código no se registra en logs.
- **Equipo confiable:**
  - un token aleatorio guardado en el navegador; M01 guarda solo su SHA-256, el navegador (User-Agent) y el vencimiento;
  - el usuario lo puede quitar.
  - Plazo: 15 días, igual que SmartSIG (decidido por Luis Roldan el 21/12/2026). Va en `@ConfigurationProperties`, así que se puede acortar sin cambiar código si se cambia la política.
- **A quién se le pide:** a todos los usuarios, como en SmartSIG (decidido por Luis Roldan el 21/12/2026). Si más adelante se decide pedirlo solo a algunos roles, será una lista configurable; aun así, los roles privilegiados nunca quedan sin segundo factor (estudio PUCP).
- **Tablas en la base:** las está configurando el DBA (Oswaldo), que entregará los scripts (ADR-030 §5, punto 4, 21/12/2026). M01 implementa el segundo factor y el equipo confiable cuando lleguen y se revisen contra esta sección.
- **Ambiente de pruebas:** el correo no sale. El código se lee de un buzón de pruebas, no de la base ni de los logs.

### 3.6 Migración de usuarios (ajusta la especificación de M01 y ADR-020)

- **Qué se migra:** solo los usuarios activos de §3.1 n.º 10, con su `Person`.
- **Contraseñas:** SmartSIG las guarda como HMAC-SHA512 con 1 000 iteraciones y *salt* (`PasswordHasher`). Ese hash es débil por rápido. Se proponen dos opciones, que se deciden al hacer la migración:
  - **a)** migrar el hash con prefijo `{legacy}` en un `DelegatingPasswordEncoder` y volver a calcularlo con Argon2 en el primer ingreso correcto;
  - **b)** no migrarlo y pedir una contraseña nueva por correo en el primer ingreso.

  **Ajustado el 22/12/2026:** la base v1.1.0 solo admite hashes `$argon2id$…` o bcrypt, sin prefijo (`CHECK` de `user_credential`), así que la opción a) no cabe y queda la b). La cuenta migrada nace `PENDING_ACTIVATION` y se activa con un `account_token` (`ACTIVATION`) enviado por correo.

  En los dos casos:
  - **nunca se migra la regla de SmartSIG que acepta cualquier contraseña de las cuentas tipo 3 (`DINA:%`)** (`BytssPasswordEncoder`);
  - esas cuentas no se migran con contraseña (ADR-015 §3.6).
- **Roles:** no se migran los 234 de SmartSIG (§3.1 n.º 8). Los roles de los usuarios migrados se asignan al corte según lo que hacen en SMR (responsable técnico, evaluador, panelista, personal), con la lista que entregue PROCIENCIA.
- **No se migran:**
  - `user_menu`, `menu`, `menu_role`, `application` y las tablas `app_*` y `seg_*`;
  - las sesiones y los equipos confiables vigentes: el usuario vuelve a validar el código en su primer ingreso.

### 3.7 Auditoría de sesiones (ajusta ADR-024 §3.4 y ADR-026 §3.7)

Las sesiones ya no las registra Cognito. Ahora las registra M01.

**Ajustado el 21/12/2026 (ADR-030 §5, punto 3):** se adopta el diseño del DBA. Los hechos de sesión van a la base de auditoría, no al logger `AUDIT`, con dos excepciones.

- **Qué registra M01 como `SESSION` en su `audit_outbox`** (M0 lo guarda en `ssg_audit.audit_entries`, se consulta en `v_login_log` y en la ventana de M0; obligatorio, la política no lo descarta):
  - inicio de sesión correcto y fallido sobre una cuenta que existe (el fallo en una transacción propia, para que no se pierda);
  - código enviado, aceptado y bloqueado;
  - bloqueo, pedido de activación y activación de la cuenta;
  - cierre de sesión (por el usuario, remoto, por cambio de contraseña o por reúso del token de renovación);
  - equipo confiable registrado y quitado;
  - cambio y recuperación de contraseña.
- **Qué queda solo en el logger `AUDIT` (CloudWatch, 2 años):**
  - las renovaciones: una por usuario activo cada ~15 min llenaría `audit_entries`, y la última queda en `user_session.last_seen_at`;
  - los intentos con una cuenta que no existe: no tienen usuario al que asociarse y son los que multiplica un ataque; llevan alarma (R2).
- **Sin `DATA_CHANGE` por el ingreso (21/12/2026):** el ingreso cambia campos de dos agregados de auditoría obligatoria. Esos cambios no generan `DATA_CHANGE`, porque ya quedan como `LOGIN`, `LOGIN_FAILED` y `ACCOUNT_LOCKED`; así cada ingreso no duplica sus entradas. Es lo mismo que hacen los procedimientos de ejemplo del DBA, que solo escriben `SESSION`. Los campos son:
  - `app_user.last_login_at` (`AppUser`);
  - `failed_attempts`, `last_failed_at` y `locked_until` de `user_credential` (`UserCredential`).

  Los demás cambios de esos agregados sí van como `DATA_CHANGE`, porque no son parte del ingreso:
  - el estado, el tipo y el vínculo con la persona;
  - el cambio de contraseña, sin el hash;
  - un desbloqueo hecho a mano por un administrador.

  Detalle en ADR-026 §3.5.1.
- **Qué no se registra:** contraseña, código, tokens, correo ni datos personales. Solo el `public_id` del usuario, `sid`, IP, navegador, resultado y `correlationId`.
- **Sesiones vigentes:** `user_session` en `ssg_security` guarda solo las sesiones vigentes, para poder cerrarlas. No es el registro de auditoría.
- **Cognito:** registra los accesos de las aplicaciones, no los de las personas.

### 3.8 Riesgos de seguridad y mitigaciones (sin BFF)

Este diseño tiene cuatro riesgos, marcados R1 a R4 en el diagrama del flujo del documento de M01.

- **Sin BFF.** No se agrega un *Backend for Frontend* que guarde los tokens y la credencial de Cognito en un servidor. El frontend se despliega estático (S3 con CloudFront o Amplify; reunión de arquitectura del 11/12/2026) y no contempla un servidor propio. Además, ADR-022 no tiene BFF. Por eso R1 se cierra por diseño y R4 solo se reduce.

- **R1 · Credencial de Cognito de la aplicación web en el navegador** (propuesta de dos capas de infraestructura). **Desaparece:**
  - La aplicación web es un cliente público, sin credencial de Cognito (§3.4).
  - El gateway no valida el token del usuario: lo hace cada API (§3.4).
  - `client_credentials` queda para las APIs entre sí y para PIFC y otros consumidores con servidor.
  - Para limitar el uso a la aplicación de SMR: CORS solo para sus dominios, límite por IP en el gateway y WAF.
- **R2 · Rutas sin token en M01** (inicio de sesión, código, renovación y recuperación): fuerza bruta y enumeración de cuentas. **Se reduce:**
  - Límite por IP en el gateway y por cuenta en M01, con contadores en Redis (protección ante picos, ADR-004).
  - Bloqueo fijo de la cuenta, como lo dejó el DBA (ajustado el 22/12/2026; antes era progresivo). Al llegar a `max_failed_attempts` fallos (5) la cuenta queda bloqueada `lockout_minutes` minutos (15). Los dos valores están en `account_type`, por tipo de cuenta, y se cambian sin migración. M01 los lee de la base, no de `@ConfigurationProperties`.
  - CAPTCHA después de 3 fallos. Lo maneja M01 y no depende de la base.
  - Misma respuesta y mismo tiempo si la cuenta no existe: Argon2 contra un hash ficticio.
  - Recuperación con respuesta neutra («si la cuenta existe, te enviamos un correo»).
  - Un código nuevo del segundo factor anula el anterior.
  - Alarmas cuando los fallos por cuenta o por IP pasan un umbral: de CloudWatch sobre el logger `AUDIT` para las cuentas que no existen, y sobre las métricas de M01 para todas (§3.7).
- **R3 · M01 autentica y emite los tokens:** código de seguridad propio, y M01 se vuelve crítico para iniciar sesión. **Se reduce:**
  - Servidor de autorización de Spring Security, sin criptografía propia (§3.3).
  - Clave privada de firma solo en M01, en un Secret de EKS, con `kid` y rotación: la clave anterior sigue en el JWKS mientras haya tokens firmados con ella.
  - Las APIs guardan el JWKS en caché: si M01 cae, solo fallan el inicio de sesión y la renovación, y los tokens emitidos sirven hasta vencer (15 min).
  - Al menos dos instancias y un bulkhead propio para las rutas de autenticación.
  - Pruebas de seguridad por regla y pentest antes de producción.
- **R4 · Tokens en el navegador:** un XSS puede robarlos. **Se reduce:**
  - M01 entrega el token de renovación en una cookie `HttpOnly`, `Secure` y `SameSite=Strict`, con `Path` limitado a su ruta de renovación: el JavaScript no puede leerla.
  - Los tokens de acceso viven solo en memoria, nunca en `localStorage` ni `sessionStorage`.
  - Si se reusa un token de renovación ya rotado, M01 revoca toda la sesión (`sid`).
  - CSP estricta en el frontend; DPoP (RFC 9449) queda como opción.
  - Las aplicaciones y el gateway deben ser subdominios del mismo dominio, para que la cookie `SameSite` viaje; por confirmar con infraestructura.

- **Lo que cambia en el contrato de M01:**
  - el inicio de sesión, la validación del código y la renovación entregan el token de renovación en `Set-Cookie`, nunca en el cuerpo;
  - la renovación lee la cookie, y su protección CSRF la dan `SameSite=Strict` y una cabecera propia obligatoria;
  - el cierre de sesión borra la cookie y revoca el `sid`.
- **Origen:** el informe de ethical hacking de SmartSIG (H-22) encontró los tokens en `localStorage`, compartidos entre SIG y el portal, y recomienda la misma cookie y los tokens en memoria.

### 3.9 Inicio de sesión de postulantes con CTI Vitae (propuesto; falta aceptar el riesgo residual)

> **En espera (21/12/2026):** CTI Vitae no se trata en el desarrollo inicial de SMR (ADR-030 §5, punto 7). M01 no habilita este ingreso hasta que se retome.

Todo postulante se registra con CTI Vitae (decisión del 17/12/2026). Lo ideal es que CONCYTEC ofrezca OIDC con *authorization code* + PKCE (ADR-015 §3.6), y se le sigue pidiendo. Mientras no lo entregue, se usa su OAuth2 actual (flujo implícito), con el token validado en el servidor de M01.

**Resultado de la prueba del 19/12/2026** (con una cuenta propia; las llamadas con token se hicieron desde una PC, y desde el servidor de test solo se comprobó la salida a CONCYTEC):

| Tema | Resultado | Consecuencia en M01 |
| :-- | :-- | :-- |
| Redirección | Devuelve `access_token`, `token_type`, `state` y `expires_in=59` | `state` sirve contra CSRF. Hay menos de un minuto para validar el token |
| `tokeninfo` | Solo `access_token`, `token_type`, `expires_in` y `scope=read`; sin usuario, `aud` ni `client_id` | **No se puede saber para qué aplicación se emitió el token** |
| `user/info` | Con el token en la URL, devuelve los datos de la persona (incluidos `tipoDocumento`, `nroDocumento`, `idInvestigador` y `email`) | Es la única fuente de la identidad |
| Token en `Authorization: Bearer` | `tokeninfo` responde `200` con cuerpo vacío y `user/info` responde `500` | El token va en la URL, y un `200` sin cuerpo no es un token válido |
| Token inventado o vencido | `401` con `invalid_token`; `error_description` repite el token completo | Se distingue de una caída de CONCYTEC. Ese campo nunca se registra |
| Cierre de sesión en CONCYTEC | El token sigue sirviendo hasta vencer | M01 no depende del cierre de sesión de CONCYTEC |

**Flujo:**
1. El frontend redirige a CONCYTEC con el `client_id` propio de SMR y un `state` aleatorio emitido por M01 y ligado al navegador con una cookie `HttpOnly` de corta duración.
2. Al volver, el frontend quita el fragmento de la URL y envía a M01 el `access_token` y el `state` en el cuerpo de un POST, de inmediato. No envía ningún dato de la persona.
3. M01 comprueba el `state` y llama a `user/info`. La identidad sale solo de esa respuesta. No hace falta llamar a `tokeninfo`: no agrega nada que sirva para autorizar.
4. M01 busca o crea la `Person` y el `User` por tipo y número de documento.
5. M01 pide el segundo factor por correo (§3.5) y emite sus propios tokens (§3.3). El token de CONCYTEC se descarta y nunca se guarda.

**Reglas:**
- **Segundo factor obligatorio**, salvo equipo confiable. SmartSIG lo omite en estas cuentas; SMR no, porque es lo que frena el uso de un token ajeno (ver el riesgo residual). En una cuenta existente el código va al correo registrado en M01, no al que devuelva CONCYTEC.
- **Un solo uso:** M01 guarda en Redis el hash del token durante 2 minutos (deduplicación temporal, ADR-004) y rechaza su repetición. Si Redis no responde, sigue con `log.warn`: el vencimiento y el segundo factor continúan protegiendo.
- **Token fuera de logs:** la URL de la llamada, `error_description` y los mensajes de excepción del cliente HTTP se excluyen de logs, trazas y métricas.
- **Errores:** `401` de CONCYTEC → `401`, y el usuario vuelve a ingresar. Tiempo agotado, `5xx`, o `200` vacío o sin documento → `503 dependency-unavailable`. Nunca se crea una sesión sin una respuesta completa.
- **Dónde vive:** un cliente ACL en `platform-security-infrastructure/client/`, detrás de un puerto, con timeout, circuit breaker y bulkhead. No pasa por M10, para que el token no salga de M01; M10 sigue atendiendo las consultas de datos de DINA y CTI Vitae.

**Riesgo residual, por aceptar por escrito:** como CONCYTEC no informa el `client_id`, M01 aceptaría un token emitido para otra aplicación registrada en CONCYTEC. Quien obtenga un token vigente de otra persona podría presentarlo con un `state` propio. Lo limitan la vigencia de unos 59 segundos, el uso único y, sobre todo, el segundo factor en el correo de la víctima. `state` no lo evita. Si el riesgo no se acepta, no hay inicio de sesión con CTI Vitae hasta que CONCYTEC entregue OIDC.

**Se pide a CONCYTEC:**
- un `client_id` propio de SMR, con los `redirect_uri` de cada ambiente;
- OIDC con *authorization code* + PKCE o, como mínimo, el `client_id` en la respuesta de `tokeninfo`;
- que acepte el token en la cabecera `Authorization`.

**Por comprobar al implementar:**
- la respuesta de `user/info` (no solo la de `tokeninfo`) ante un token inválido o vencido;
- si CONCYTEC entrega el mismo token cuando el usuario vuelve a ingresar antes de que venza: en ese caso el uso único rechazaría un segundo ingreso legítimo, y el usuario tendría que esperar hasta un minuto.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - Sin costo por usuario en Cognito y sin Lambda.
  - Roles, menús y asignaciones en un solo lugar, auditados en M0 y disponibles para la revisión semestral de privilegios (ADR-024).
  - El emisor de usuarios es el mismo en desarrollo y en producción: desaparece la diferencia entre `cognito:groups` local y real.
  - Modelo de autorización más simple que el de SmartSIG: solo por rol, una aplicación, sin `user_menu` (446 450 filas que no se migran).
  - La multientidad deja de bloquear el diseño de los demás módulos.
- **Riesgos / Compensaciones:**
  - **Código de seguridad propio:** vuelve el riesgo que ADR-015 quería evitar con un servicio gestionado. Se acota así:
    - servidor de autorización de Spring Security y Nimbus, sin emisor hecho a mano (§3.3);
    - claves asimétricas por ambiente; la privada nunca sale de M01;
    - pruebas de seguridad por regla;
    - revisión de seguridad antes de producción.
  - **El gateway no frena tokens inválidos de usuario:** esas peticiones llegan a los microservicios, y una API que olvidara validar quedaría expuesta. Medidas:
    - negar por defecto y pruebas de seguridad obligatorias por API (§3.4);
    - límite por IP en WAF y red privada para las APIs.
  - **M01 es crítico para iniciar sesión:** si cae, nadie entra, aunque las sesiones abiertas siguen funcionando hasta que vence el token. Medidas:
    - al menos dos instancias;
    - bulkhead propio del inicio de sesión, separado de `notification`;
    - límite de peticiones en los cierres de convocatoria.
  - **El segundo factor depende del correo:** si el envío falla, nadie entra sin un equipo confiable. Medidas:
    - cola propia de `notification` para estos correos, con prioridad;
    - alarma cuando fallen los envíos.
  - **Varios tokens en el frontend:** el frontend guarda un token por API (habitualmente entre 3 y 6 por pantalla) y los renueva juntos, en una sola llamada, antes de que venzan. M01 firma más tokens, pero firma en local, sin costo por usuario. A cambio, un token robado sirve en una sola API durante 15 minutos como máximo.
  - **Revocación con retraso:** quitar un rol tarda hasta la vida del token de acceso. Desactivar a un usuario revoca su sesión de inmediato, pero el token emitido sigue válido hasta vencer. Por eso la vida del token es corta.
  - **Rutas públicas en M01:** son blanco de fuerza bruta y de enumeración de cuentas. Por eso tienen límites, bloqueo y respuestas genéricas (§3.3 y §3.8, R2).
  - **Tokens en el navegador, sin BFF:** un XSS puede usar la sesión mientras la página está abierta. La cookie `HttpOnly`, los tokens en memoria y la CSP lo reducen, pero no lo eliminan (§3.8, R4).
  - **CTI Vitae y Google (ADR-015 §3.6):**
    - el inicio de sesión federado ya no pasa por Cognito;
    - Google: M01 debe validar la firma, `iss` y `aud` del *ID token* contra el JWKS de Google, nunca decodificarlo sin verificar como SmartSIG;
    - CTI Vitae: M01 valida en el servidor el `access_token` con `user/info` y exige el segundo factor (§3.9). Falta aceptar por escrito el riesgo residual.
- **Ajustes a otros ADR (aplicados el 21/12/2026):**
  - **ADR-015:**
    - §3.2: `roles` reemplaza a `cognito:groups`, y hay dos emisores;
    - §3.3: los roles ya no son grupos de Cognito;
    - §3.4: M01 emite el token del usuario;
    - §3.6: federación en M01, y el flujo implícito de CONCYTEC se admite solo con las reglas de §3.9, mientras no haya OIDC;
    - §4: la migración de usuarios a Cognito ya no aplica.
  - **ADR-017:** §1 y §3.1, la emisión del token del usuario pasa a `access` de M01.
  - **ADR-022:** rutas de inicio de sesión de M01 sin token, y rutas de usuario sin autorizador en el gateway (ya aplicado en ADR-022 §3.7).
  - **ADR-024 §3.4 y ADR-026 §3.7:** las sesiones de usuario las registra M01: como `SESSION` en `ssg_audit` y, las renovaciones y los intentos con cuentas inexistentes, en `AUDIT` (ajustado el 21/12/2026, ADR-030 §5).
  - **ADR-028:** M01 vuelve a tener rutas sin JWT, solo las de §3.3.
- **Pendiente con infraestructura:**
  - reunión del 18/12/2026: Fernando confirmó Amazon API Gateway y que los roles del usuario se validan en el microservicio. Planteó que Cognito sea la entrada de todas las aplicaciones, también la web, y que los servicios podrían no validar seguridad. Ninguno de esos dos planteamientos se adopta aquí (§3.4 y ADR-015). La emisión del token en M01 no se trató en esa reunión; se confirmó después (§3.3);
  - la variante del gateway ya está definida: HTTP API (arquitecto y Fernando). El prefijo `/external` para consumidores externos en el mismo gateway lo aprobó Fernando el 21/12/2026 (§3.4);
  - revisión de Fernando (20/12/2026): recomendó guardar la llave de M01 en su configuración y en un Secret de EKS, y no depender del WAF. Se adopta con un par RSA y sin validación del token de usuario en el gateway (§3.3 y §3.4); Fernando dio su conformidad el 21/12/2026;
  - Fernando pidió tratar el front del PGFC (el portal) como interno, igual que el de SmartSIG. Falta saber si ese front llama solo a su propio backend y si ese backend comparte red con SmartSIG;
  - §3.7 resuelto el 21/12/2026: sesiones en `ssg_audit` (diseño del DBA), salvo renovaciones e intentos con cuentas inexistentes;
  - §3.8: que las aplicaciones y el gateway compartan dominio para la cookie de renovación, y los límites por IP, CORS y WAF en el gateway;
  - el número de usuarios activos para dimensionar M01 (Fernando).
- **Pendiente con PROCIENCIA:**
  - lista de roles a partir de los 10 del estudio PUCP (ya decididos el 21/12/2026: equipo confiable de 15 días, segundo factor para todos y sesión de 30 minutos de inactividad y 8 horas como máximo; se pueden cambiar sin desplegar: el plazo del equipo confiable por configuración y los de sesión en `account_type`);
  - criterio de usuarios activos;
  - aceptación por escrito del riesgo residual de CTI Vitae y pedido a CONCYTEC (§3.9).
- **Pendiente con el DBA:** si se acepta §3.9, ajustar el script 2 de `ssg_security` antes de ejecutarlo: `users` necesita el método de ingreso (por ejemplo `login_method`) y permitir cuentas sin contraseña de forma permanente.
- **Verificación:**
  - **Pruebas de seguridad por API**, una por regla:
    - token de M01 válido con rol: `2xx`;
    - sin rol: `403`;
    - token de M01 con la `aud` de otra API: `401`;
    - token de M01 sin `aud`: `401`;
    - token de aplicación con scopes solo de otra API: `403`;
    - sin token: `401`;
    - token vencido: `401`;
    - token firmado con otra clave: `401`;
    - emisor desconocido: `401`;
    - *ID token*: `401`;
    - token de aplicación sin scope: `403`.
  - **Pruebas del gateway**, una por regla (las prepara infraestructura):
    - ruta de usuario: `Authorization` llega sin cambios a la API, y su `401` vuelve en `problem+json`;
    - ruta `/external` sin token de Cognito o con uno de M01: `401`;
    - JWKS de M01 desde internet: `404`.
  - **Pruebas de M01**, una por regla:
    - el JWKS expone solo la clave pública, con su `kid`;
    - contraseña incorrecta;
    - código vencido;
    - código bloqueado tras 5 intentos;
    - equipo confiable vencido;
    - renovación con token ya usado (revoca la sesión);
    - cada token emitido lleva una sola API en `aud`;
    - pedir un token para una API no publicada a los usuarios: `400`;
    - cuenta inexistente con la misma respuesta que contraseña incorrecta;
    - el token de renovación llega en una cookie `HttpOnly`, `Secure` y `SameSite=Strict`, y nunca en el cuerpo;
    - renovación sin la cabecera propia obligatoria: rechazada;
    - límite por cuenta superado: rechazado aunque cambie la IP;
    - un código nuevo del segundo factor anula el anterior;
    - CTI Vitae: `state` ausente o distinto, rechazado;
    - CTI Vitae: token ya usado, rechazado;
    - CTI Vitae: `401` de CONCYTEC, responde `401`;
    - CTI Vitae: `200` con cuerpo vacío, responde `503` y no crea sesión;
    - CTI Vitae: sin equipo confiable, siempre pide el código;
    - CTI Vitae: el token no aparece en los logs cuando la llamada falla.
  - **ArchUnit:** la emisión de tokens y el hash de contraseñas solo en `platform-security-infrastructure`.
  - **Reglas:**
    - `.claude/rules/resiliencia-seguridad-operacion.md` §2 y §3, `api-openapi.md` §5, `mapa-contextos.md` y `glosario.md` se actualizaron al aceptar este ADR (21/12/2026);
    - la solicitud al DBA de `ssg_security` se prepara con `/solicitud-dba` según §3.2, §3.3 y §3.5.
