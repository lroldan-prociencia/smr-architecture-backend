# ADR-019: Token de SIAF Web por usuario en M07

- **Estado:** Aceptado
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:** M07 `siaf-integration` (infrastructure, api); relación con M06 `expenditure-execution`
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

Las APIs de registro de SIAF Web (certificación, compromiso anual, compromiso mensual y devengado) exigen un token del MEF emitido para el **registrador SIAF** que autoriza cada operación. El MEF lo emite con `grant_type=password` (usuario y contraseña del registrador) y devuelve `access_token`, `expires_in`, `refresh_token` y `refresh_expires_in`. No ofrece una credencial de sistema para registrar operaciones.

En SMR el envío a SIAF es asíncrono: M07 recibe la operación, la guarda y la envía una tarea por cola (ADR-011 y ADR-012), con reintentos si SIAF no responde. Por eso el token del registrador tiene que esperar en algún lugar hasta el envío.

### Qué hace SmartSIG (`siaf.api`, no replicar)

- El usuario y la contraseña del SIAF **no** se guardan en la base de datos, pero pasan por el backend: el frontend los envía en Base64 (no es cifrado) como parámetro de una petición **GET** (`/siafweb/authorization?params=…`), así que quedan en los logs de acceso del gateway y del servidor.
- El `access_token` se guarda en texto plano en `siafweb_cab.token_access`, junto a la operación, y se devuelve al frontend.
- `logger.info(response.toString())` escribe en el log la respuesta completa del MEF, con `access_token` y `refresh_token`.
- Si el token vence antes del envío, la operación queda como rechazada por SIAF y hay que reenviarla.
- Las respuestas pendientes se consultan con una cuenta de sistema del SIAF guardada en la configuración, y hay además credenciales del SIAF escritas en el código de un job. Esto último se informa a PROCIENCIA para que cambie esa contraseña.

### Reglas vigentes

ADR-004 y `mapa-contextos.md` §3 solo dicen que los tokens hacia servicios externos van en la memoria de cada instancia y no en Redis. Eso cubre tokens de sistema, no el token de un usuario que debe esperar hasta el envío. ADR-007 solo cubre credenciales en Git. `estandares-codigo.md` §4 prohíbe registrar secretos en logs. Ninguna regla dice cómo guardar un token de usuario en la base de datos.

## 2. Opciones Evaluadas

1. **Opción A (Elegida): credenciales solo de paso y token cifrado con vencimiento en el esquema de M07.** El envío sigue siendo asíncrono y con reintentos; si SIAF no responde, el usuario no vuelve a escribir su contraseña mientras el token esté vigente. Requiere cifrado, gestión de clave y limpieza.
2. **Opción B: enviar a SIAF dentro de la misma petición del usuario, sin guardar el token.** No guarda ningún secreto, pero choca con el outbox y los reintentos (ADR-011): si SIAF está lento o caído, la petición falla y el usuario debe volver a autorizar. Tampoco sirve para envíos en lote.
3. **Opción C: guardar el usuario y la contraseña del registrador (cifrados) para pedir tokens cuando haga falta.** Descartada: guarda una credencial permanente de una persona, que además sirve para entrar al SIAF por otras vías.
4. **Opción D: llevar el token en el mensaje de la cola.** Descartada: el token quedaría en RabbitMQ, en reintentos y en la DLQ, fuera del control de M07 y sin borrado.

## 3. Decisión Tomada

### 3.1 Credenciales del registrador: solo de paso

- El registrador autoriza el envío en M07 con una operación propia (por ejemplo `POST /v1/siaf-authorizations`), con el usuario y la contraseña del SIAF en el **cuerpo**, sobre TLS. Nunca en la URL, en cabeceras propias ni en Base64 como sustituto de cifrado.
- M07 los usa una sola vez para pedir el token al MEF en su ACL (`*-infrastructure/client/`) y los descarta. No se guardan en ningún lugar, no se registran en logs (tampoco el usuario SIAF, que es un número de documento) y no viajan en eventos, colas, outbox ni respuestas.
- Credenciales rechazadas por el MEF: `422` con código propio de M07 (ejemplo: `siaf-credentials-rejected`). MEF no disponible: `503` `dependency-unavailable` (ADR-016).

### 3.2 Token del registrador: cifrado, con vencimiento y solo en M07

- Se guarda en una tabla del esquema de M07 (propuesta al DBA con `/solicitud-dba`, ejemplo `siaf_access_tokens`) con:
  - el token cifrado con **AES-GCM** (vector de inicialización único por registro);
  - la versión de la clave, para poder rotarla;
  - `expires_at`, calculado con el `expires_in` del MEF;
  - el usuario de SMR que autorizó (`sub` opaco del token de Cognito), no el usuario SIAF.
- Las operaciones que autoriza ese registrador referencian el token por su id.
- La clave de cifrado es una credencial de servicio: en desarrollo, en `backend-config` (ADR-007); en producción, en el gestor de secretos o KMS. Nunca en Git ni en la base de datos.
- **No se guarda el `refresh_token`**, para no alargar el tiempo en que un token robado sirve.
- El token se descifra solo dentro del adaptador de M07 que llama al MEF. El dominio y la aplicación ven un identificador, nunca el valor.

### 3.3 Vida corta

- El token se borra apenas se envían todas sus operaciones (no hace falta esperar la respuesta del SIAF, que se consulta con la cuenta de sistema, §3.5), y si no, cuando vence, con una limpieza diaria como tarea de nivel 1 (ADR-012, en lotes con `SKIP LOCKED`, igual que ADR-014).
- Si vence antes del envío, la operación pasa a un estado propio de «requiere volver a autorizar» (ejemplo `REAUTHORIZATION_REQUIRED`), distinto del rechazo del SIAF, y no se reintenta hasta que el registrador vuelva a autorizar. Lo mismo si el MEF responde `401` o `403` al enviar.

### 3.4 El token nunca sale de M07

- No va en respuestas de la API.
- No va en eventos ni en el outbox: la tarea en cola (`smr.siaf-integration.tasks`) lleva solo el id de la operación.
- No se registra en logs, ni la respuesta del MEF al pedirlo.
- Ninguna otra API lo pide ni lo recibe: M06 solo manda la operación y recibe el resultado por evento.

### 3.5 Cuenta de sistema para consultas

Las lecturas que no registran operaciones (respuestas pendientes, metas, PIM, PCA, listas de referencia) usan una cuenta de sistema de M07. Así funciona hoy SmartSIG: un único usuario hace todas las consultas y los demás solo registran, y la cuenta de sistema obtiene sin problema las respuestas de operaciones enviadas con el token de otro usuario (confirmado por el usuario el 2026-12-16). El token del registrador también serviría para consultar, pero no se usa para eso: así puede borrarse apenas se envía la operación, sin esperar la respuesta del SIAF.

- su usuario y contraseña son una credencial de servicio en `backend-config` (ADR-007), con respaldo en variables de entorno;
- su token se guarda en la memoria de cada instancia y se reutiliza hasta su vencimiento (ADR-004), nunca en Redis ni en la base de datos;
- no se usa para registrar operaciones.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - Ninguna credencial de persona queda guardada en SMR.
  - Un token robado de la base de datos no sirve sin la clave, y uno vigente dura lo que decida el MEF y nada más.
  - El envío sigue siendo asíncrono, con reintentos ante fallas temporales del SIAF.
  - El vencimiento del token deja de confundirse con un rechazo del SIAF.
- **Riesgos / Compensaciones:**
  - Hay que gestionar la clave de cifrado y su rotación (volver a cifrar o esperar el vencimiento de los tokens con la versión anterior).
  - Si el envío se demora más que la vida del token, el registrador debe volver a autorizar. Conviene enviar apenas se autoriza.
  - Depende de que el MEF mantenga el flujo `grant_type=password`. Si lo cambia, se revisa este ADR.
- **Verificación:**
  - Prueba de que el token se guarda cifrado y que una lectura directa de la tabla no lo devuelve en claro.
  - Prueba de que la respuesta de la API, el mensaje de la cola y el evento no contienen el token.
  - Prueba de que un token vencido pone la operación en «requiere volver a autorizar» y no la envía.
  - Prueba de que la limpieza borra los tokens usados o vencidos.
  - Revisión en `/revision-pull-request` de que no se registran en logs ni las credenciales ni la respuesta del MEF.
