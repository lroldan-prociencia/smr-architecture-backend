# ADR-015: Emisor de tokens (Amazon Cognito en producción, emisor local en desarrollo y pruebas), scopes, roles y autenticación entre APIs

- **Estado:** Aceptado
- **Ajustado por ADR-029 (aceptado el 21/12/2026):** Cognito solo autentica aplicaciones; los usuarios, sus credenciales, el segundo factor y los roles viven en M01, que emite el token del usuario (`RS256`, `aud` por API) con el claim `roles` en lugar de `cognito:groups`. Cada API acepta dos emisores: M01 para usuarios y Cognito para aplicaciones. Reemplaza §3.2 (fila `cognito:groups` y validación sin `aud` para los tokens de M01), §3.3 (roles), §3.4 (M01 emite tokens), §3.6 (federación en M01) y la migración de usuarios a Cognito de §4. Para aplicaciones y entre APIs (`client_credentials`, §3.5) no cambia nada. No se implementan grupos de Cognito para usuarios.
- **Fecha:** 2026-12-09
- **Contexto / Módulo afectado:** Todas las APIs de SMR · `*-bootstrap` (Resource Server y clientes OAuth2), `*-api` (`@PreAuthorize`), `*-infrastructure` (clientes HTTP salientes); M01 `platform-security`
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

En SmartSIG los tokens los emite `oauth-server`, código propio con tres problemas:

- **Clave compartida:** los 14 servicios usan la misma clave de firma. Si se filtra en uno, se pueden falsificar tokens para todos.
- **Dependencia de core-api:** cada inicio de sesión llama a core-api, así que si core-api cae nadie entra.
- **Código de seguridad propio:** el equipo mantiene la emisión y renovación de tokens, la rotación de claves y la federación con Google y CTI Vitae.

El informe recomienda pasar la identidad a un servicio gestionado.

Restricciones:

- Cada API valida el JWT por su cuenta (Zero Trust, ya en `resiliencia-seguridad-operacion.md`).
- El ambiente de producción usará Amazon Cognito. **No existe un ambiente Cognito para desarrollo ni pruebas**, y desarrollar o probar no puede depender de él ni de sus restricciones (crear usuarios, grupos, clientes o scopes).
- El código debe ser el mismo en todos los ambientes: lo único que cambia es la configuración.
- Ya existe en `service-template` el perfil `local-jwt`, que valida tokens firmados con una clave RSA local generada por `tools/local-jwt/generate-local-token.sh`.

## 2. Opciones Evaluadas

**Emisor de tokens en producción:**

1. **Amazon Cognito (Elegida).**
   - Ventajas: servicio gestionado con OIDC; claves asimétricas con rotación y JWKS públicos; inicio de sesión federado (Google, OIDC, SAML); `client_credentials` con scopes propios.
   - Desventajas:
     - los *access tokens* no traen `aud`;
     - los scopes propios llevan el prefijo del *resource server*;
     - los tokens `client_credentials` tienen costo por emisión.
2. **Keycloak propio.**
   - Ventajas: sin costo por token y mismo producto en todos los ambientes.
   - Desventajas: hay que operarlo.
   - Descartada porque producción usará Cognito.
3. **Mantener o reescribir `oauth-server`** (por ejemplo con Spring Authorization Server).
   - Descartada: conserva código de seguridad propio y sus riesgos.

**Emisor en desarrollo y pruebas:**

1. **Emisores locales que imitan la forma de los tokens de Cognito (Elegida):**
   - el perfil `local-jwt` existente, para ejecutar una API sola;
   - *Mock OAuth2 Server* en contenedor, cuando hace falta un endpoint de tokens (`client_credentials` entre APIs) o un ambiente de pruebas compartido.
   - Ventajas: sin dependencia de AWS, emiten cualquier usuario, grupo o scope, y el código no cambia.
2. **Desactivar la seguridad en desarrollo (`permitAll`).**
   - Descartada: esconde errores de autorización hasta producción y contradice Zero Trust.
3. **Un pool de Cognito para pruebas.**
   - Descartada: no existe ese ambiente y traería sus restricciones al desarrollo.

**Autenticación entre APIs:**

1. **OAuth2 `client_credentials` sobre TLS (Elegida).** Cada API es un cliente en el emisor con sus propios scopes.
2. **mTLS.**
   - Requiere una infraestructura de certificados (PKI) o una malla de servicios que SMR no tiene.
   - No se adopta; se reconsidera con un ADR nuevo si se incorpora una malla de servicios.

## 3. Decisión Tomada

### 3.1 Emisor por ambiente

| Ambiente | Emisor | Configuración |
| :------- | :----- | :------------ |
| Producción | Amazon Cognito (User Pool de SMR) | `issuer-uri` = `https://cognito-idp.<region>.amazonaws.com/<userPoolId>` |
| Desarrollo local de una API | Perfil `local-jwt` (clave RSA local) | Tokens generados con el script; clave fuera del repositorio (`backend-config/local-jwt/`) |
| Desarrollo con varias APIs y ambiente de pruebas | *Mock OAuth2 Server* en contenedor | `issuer-uri` apuntando al contenedor; emite tokens de usuario y de `client_credentials` |
| Pruebas automáticas | Sin emisor | `@WebMvcTest` con tokens simulados (`jwt()` de `spring-security-test`); integración con *Mock OAuth2 Server* en Testcontainers |

- El emisor de cada ambiente se configura en `backend-config/*.properties` (ADR-007).
- **Ningún ambiente desactiva la validación del token.**
- El perfil `local-jwt` no puede activarse en producción, y una prueba de configuración lo verifica.

### 3.2 Forma del token (igual en todos los ambientes)

Los emisores locales generan los tokens **con la misma forma que Cognito**, para que lo que funciona en local funcione en producción:

| Claim | Contenido | Uso en las APIs |
| :---- | :-------- | :-------------- |
| `iss` | URL del emisor | Se valida (salvo en `local-jwt`, que valida firma y expiración) |
| `exp` | Expiración | Se valida |
| `token_use` | `access` | Se valida: se rechazan los *ID tokens* |
| `client_id` | Cliente que pidió el token | Se valida contra la lista de clientes permitidos de la API. Reemplaza a `aud`, que los *access tokens* de Cognito no traen |
| `sub` | Identificador opaco del usuario o del cliente | Identidad que llega al comando (sin PII) |
| `scope` | Scopes separados por espacio, con prefijo `smr-<api>/` | Se convierten en autoridades `SCOPE_…` |
| `cognito:groups` | Grupos del usuario (solo en tokens de usuario) | Se convierten en autoridades `ROLE_…`. **Reemplazado por ADR-029:** los tokens de usuario los emite M01 con el claim `roles` |

- **Conversión de claims:** se hace en `*-bootstrap/config/` con un `JwtAuthenticationConverter`, más los validadores de `token_use` y `client_id`.
- **Lo que no se usa:** no se usa la regla genérica de `aud` (`audiences`) de Spring, porque Cognito no la emite en los *access tokens*.
- **Datos personales:** no se agregan claims personales al token. Los datos del usuario se consultan a la API dueña.

### 3.3 Convención de scopes y roles

- **Resource server:** cada API es un *resource server* con identificador `smr-<api>` (por ejemplo `smr-contest-submission-evaluation`).
- **Scopes:** con la forma `smr-<api>/<resource>:<action>`. `<resource>` es el plural en `kebab-case` del glosario y `<action>` es `read` o `write`, más acciones de negocio cuando haga falta (por ejemplo `submissions:submit`).
  - Ejemplo: `@PreAuthorize("hasAuthority('SCOPE_smr-contest-submission-evaluation/contests:read')")`.
  - Los scopes actuales de `service-template` (`catalog-items:read`) se migran a esta forma al implementar.
- **Roles de usuario** (ajustado por ADR-029: se guardan en M01 y viajan en el claim `roles` del token de M01, ya no como grupos de Cognito; el nombre se mantiene)**:** son grupos de Cognito con el nombre `smr-<role>` en inglés y `kebab-case` (por ejemplo `smr-evaluator`, `smr-contest-manager`). Cada rol se agrega a `glosario.md`.
- **Qué controla el token y qué controla la API:**
  - el token lleva permisos gruesos: el scope (qué puede hacer el cliente) y el rol (qué tipo de usuario es);
  - la autorización sobre un recurso concreto, por ejemplo si este evaluador tiene asignada esta evaluación, la resuelve cada API con sus propios datos;
  - ninguna API consulta a otra en cada petición para autorizar.

### 3.4 M01 `platform-security`

> **Reemplazado por ADR-029 §3.3:** M01 autentica a los usuarios y emite su token; no sincroniza grupos con Cognito.

- No emite tokens.
- Es dueña de los datos de negocio de autorización: usuarios de SMR, asignación de roles y menús.
- Sincroniza la pertenencia a grupos con Cognito mediante un adaptador en `*-infrastructure`, detrás de un puerto.
- En desarrollo y pruebas, ese adaptador se reemplaza por uno local.

### 3.5 Autenticación entre APIs

- Cada API que llama a otra se registra como cliente con `client_credentials`, y solo con los scopes que necesita (mínimo privilegio).
- El cliente HTTP saliente obtiene el token con el gestor de clientes OAuth2 de Spring y **lo reutiliza hasta poco antes de que venza**. Nunca pide un token por llamada, porque además Cognito cobra por emisión.
- Se propaga `X-Correlation-Id`.
- El token del usuario no se reenvía a otra API.
- El secreto del cliente vive en `backend-config` o en variables de entorno (ADR-007).
- Los consumidores de RabbitMQ no usan tokens: actúan con su identidad de servicio en el broker (ADR-010).

### 3.6 Federación

- **Google:** se configura en Cognito como proveedor federado OIDC. Cognito valida la firma del token de Google; las APIs nunca reciben ni decodifican tokens de Google.
- **CTI Vitae:**
  - **Situación actual:** CONCYTEC expone OAuth2 sin OIDC en `WS-DinaCONCYTEC`:
    - `/api/oauth/authorize`, solo con flujo implícito (`response_type=token`);
    - `/api/v1/tokeninfo`;
    - `/api/v1/user/info`.
    
    No emite `id_token`, y Cognito solo federa proveedores OIDC o SAML.
  - **Decisión:** se pide a CONCYTEC un proveedor **OIDC con flujo *authorization code* + PKCE**, con documento de descubrimiento (`/.well-known/openid-configuration`), JWKS y un cliente registrado para SMR.
  - **Cuando exista,** CTI Vitae se agrega en Cognito como proveedor OIDC federado, sin código en las APIs. El token que reciben las APIs tiene la misma forma que cualquier otro (§3.2).
  - **Mientras CONCYTEC no lo entregue,** el inicio de sesión con CTI Vitae **no está disponible en SMR**. Los usuarios entran con cuenta propia de Cognito o con Google.
  - **Qué no se hace:**
    - no se implementa el flujo implícito;
    - no se usa autenticación personalizada de Cognito con Lambda;
    - no se construye un puente OIDC propio;
    - no se piden credenciales de CTI Vitae en SMR.
  - **Opciones descartadas:**
    - **ORCID por OIDC como sustituto:** se evaluó y no se adopta.
    - **Lambda que valide el token contra `tokeninfo`:** es código que solo existiría en producción y no se puede probar en local.
- **Antecedente en el legado** (motivo de las reglas anteriores):
  - el inicio de sesión con CTI Vitae de SmartSIG no valida el token en el servidor: `core-api` decodifica un JSON en Base64 armado por el navegador y acepta cualquier contraseña para los usuarios `DINA:%`;
  - el de Google decodifica el JWT sin verificar su firma.
  - En SMR ningún dato de identidad enviado por el navegador se acepta sin una validación criptográfica, que hace Cognito.
- **Verificación con CONCYTEC (vínculo con M10, `external-integrations`):** comprobar si una persona está registrada en CTI Vitae o DINA es una consulta de negocio de `external-integrations`, no parte del inicio de sesión.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - desaparecen la clave compartida y la dependencia del inicio de sesión con una API de negocio;
  - el desarrollo y las pruebas no dependen de AWS;
  - el mismo código corre en todos los ambientes.
- **Riesgos / Compensaciones:**
  - **Diferencias entre emisores:** los emisores locales pueden apartarse de Cognito. La forma del token (§3.2) es parte del contrato, y el script de `local-jwt` y la configuración del *Mock OAuth2 Server* deben actualizarse para emitirla (`token_use`, `client_id`, scopes con prefijo, `cognito:groups`).
  - **Sin `iss` en local:** el perfil `local-jwt` no valida `iss`. Los errores de emisor solo se detectan con *Mock OAuth2 Server* o en producción.
  - **Costo:** Cognito cobra por token `client_credentials`, así que reutilizar el token es obligatorio.
  - **Validar contra Cognito real:** como no existe un ambiente Cognito de pruebas, la primera validación real ocurre en producción. Conviene una prueba de humo controlada al habilitar cada API.
  - **Usuarios del legado:** la migración de usuarios a Cognito (contraseñas, federación) se planifica aparte. Las cuentas `DINA:%` del legado no se migran como cuentas con contraseña.
  - **Dependencia externa:** el inicio de sesión con CTI Vitae depende de que CONCYTEC entregue OIDC; hasta entonces no hay inicio de sesión con CTI Vitae en SMR.
- **Verificación:**
  - **Pruebas de seguridad por API:** una por regla.
    - Sin token: `401`.
    - *ID token*: `401`.
    - `client_id` no permitido: `401`.
    - Scope faltante: `403`.
    - Rol faltante: `403`.
    - Token válido: `2xx`.
  - **Prueba de configuración:** `local-jwt` no se puede activar con el perfil de producción.
  - **Regla:** `.claude/rules/resiliencia-seguridad-operacion.md` (§2) apunta a este ADR.
