# ADR-018: Firma digital con FIRMA PERÚ en el módulo `document` de `platform-security`

- **Estado:** Aceptado
- **Ajustado por ADR-028 (16/12/2026):** todo lo que aquí se ubica en `document` de `platform-security` pasa a M11 `document-management` sin cambios de diseño: scope `smr-document-management/signature-requests:create`, eventos en `smr.document-management.events`, rutas sin JWT `/document-management/v1/signature-callbacks/**`; tablas en `ssg_documents`.
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:** M01 `platform-security`, módulo interno `document` (ADR-017), y las APIs que necesitan documentos firmados (M02, M03, M06)
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

SMR firma digitalmente contratos de subvención, actas, informes, resoluciones, certificaciones presupuestales (CCP) y memos de pago. El proveedor es **FIRMA PERÚ**, la Plataforma Nacional de Firma Digital de la PCM. SmartSIG ya lo usa y PROCIENCIA lo tiene contratado.

### 1.1 Cómo funciona FIRMA PERÚ

Según la *Guía de integración de un sistema de información web con la Plataforma FIRMA PERÚ* (PCM/SGTD, 2025):

1. El navegador carga `firmaperu.min.js` y llama a `startSignature(port, param)`. `param` es un JSON en Base64 con `param_url`, `param_token` y `document_extension`.
2. Un **componente local** que corre en el equipo del firmante (ClickOnce en Windows, Java en Linux y macOS) llama **sin la sesión del usuario** a tres URL del integrador:
   - `param_url` (`POST`, formulario con `param_token`): devuelve en Base64 los parámetros de firma;
   - `documentToSign` (`GET`): descarga el documento;
   - `uploadDocumentSigned` (`POST` multipart, campo `signed_file`): sube el documento firmado.
3. Los parámetros incluyen un **token de FIRMA PERÚ** (un JWT con vigencia). El integrador lo pide desde su servidor con `client_id`, `client_secret` y `token_url`, y la guía recomienda reutilizarlo hasta que venza.
4. La guía exige que `param_token` sea **de un solo uso y emitido por el integrador**.

Otros datos de la guía:
- `signatureLevel` admite `B`, `T` (con sello de tiempo de una TSA, `webTsa`) y `LTA`.
- `certificateFilter` es una expresión regular sobre el CN del certificado y puede exigir el DNI del firmante.
- El firmante necesita internet para la consulta de revocación y la TSL.
- En Windows funciona con DNIe o con un certificado instalado (se recomienda Edge, porque Chrome ya no admite ClickOnce). En Linux y macOS solo funciona con DNIe.

### 1.2 Cómo está en SmartSIG

`storage.api` (`/config/{idfile}` y `/upload-signed/{idfile}`) y el componente `file-header` de `byt-core-lib`. El flujo funciona, pero:

- **Las URL quedan abiertas.** Como el componente no lleva el token del usuario, el gateway deja `/api/storage/**` en `permitAll`. Cualquiera que conozca un `idfile` puede pedir la configuración, que incluye el token de FIRMA PERÚ, o subir un archivo como si fuera la versión firmada.
- **`param_token` no protege nada.** Se genera al azar en el navegador y el backend no lo valida.
- **El cliente decide las URL.** `baseUrl` llega como parámetro de la petición y con él se arma la URL de subida.
- **La firma no tiene estado.** No hay solicitud, firmante esperado, vigencia ni registro de cancelación o expiración. El único rastro es « [F]» agregado al título de la versión.
- **No se verifica el PDF recibido.** Tampoco se comprueba quién firmó.
- **La subida no es idempotente.** Subir dos veces crea dos versiones.
- **Firma sin sello de tiempo:** usa el nivel `B`.

### 1.3 Requisitos

El estudio de la PUCP (PL-HU-1, PL-HU-9 y PL-HU-11, y el documento 07) pide:
- firmar dentro de la plataforma;
- validar el certificado;
- sello de tiempo;
- PDF/A;
- verificación posterior;
- notificaciones;
- estados de la firma: generado, pendiente de firma, firmado, rechazado y expirado;
- vigencia de la solicitud;
- que firmar de nuevo anule la solicitud anterior;
- firmar solo documentos que ya no cambian.

ADR-017 ubica archivos, versiones y firma en el módulo `document` de `platform-security`.

## 2. Opciones Evaluadas

1. **FIRMA PERÚ con una solicitud de firma y tokens de un solo uso en `document` (Elegida).**
   - Ventajas:
     - usa el proveedor ya contratado y el flujo oficial de la guía;
     - cierra las URL públicas sin depender de la sesión del usuario;
     - da estado, vigencia y evidencia a cada firma;
     - el resto de las APIs solo pide la firma y reacciona a un evento.
   - Desventajas: tres URL siguen siendo públicas en el gateway (aunque protegidas por token), y la firma depende del entorno del firmante.
2. **Copiar el flujo de SmartSIG.**
   - Descartada por las fallas de §1.2.
3. **Firma en el servidor con certificados custodiados (firma centralizada o un proveedor comercial).**
   - Descartada: no es la firma personal del funcionario o del beneficiario que piden los requisitos, obliga a custodiar llaves privadas y no aprovecha el contrato vigente.
4. **Una API de firma propia.**
   - No se adopta ahora. ADR-017 §3.5 considera la exposición pública un motivo para extraer un módulo. Los tokens de un solo uso y las rutas acotadas de §3.3 bastan por ahora. Se revisa si el volumen o una auditoría lo exigen.

## 3. Decisión Tomada

### 3.1 Agregado `SignatureRequest`

El módulo `document` modela cada firma como una **solicitud de firma**, que es un agregado con su propia tabla, pedida al DBA con `/solicitud-dba`.

| Dato | Contenido |
| :--- | :-------- |
| Identidad | `SignatureRequestId` |
| Documento | `DocumentId` y `DocumentVersionId` exactos, y el hash SHA-256 de esa versión al crear la solicitud |
| Firmante esperado | `PersonId` del firmante (el DNI se obtiene del módulo `person` al iniciar y no se guarda en la solicitud) |
| Perfil | formato (`PADES`), nivel (`B` o `T`), motivo, rol del firmante, firma visible o invisible, página y posición si no es visible, firma de certificación |
| Origen | API, tipo y `id` del agregado que pidió la firma (por ejemplo `expenditure-execution`, `BudgetCertification`, `id`), para correlacionar el evento |
| Estado | `SignatureRequestStatus` |
| Tiempos | `createdAt`, `expiresAt`, `signedAt` |
| Concurrencia | `version` para bloqueo optimista (ADR-008) |

Transiciones permitidas, que el dominio rechaza fuera de esta tabla:

| De | A | Disparador |
| :- | :- | :-------- |
| — | `PENDING` | La crea un usuario o una API |
| `PENDING` | `IN_PROGRESS` | El componente canjea el `param_token` |
| `PENDING` o `IN_PROGRESS` | `SIGNED` | Se recibe y se verifica el documento firmado |
| `PENDING` o `IN_PROGRESS` | `REJECTED` | El documento recibido no pasa la verificación (§3.5) |
| `PENDING` o `IN_PROGRESS` | `CANCELLED` | El firmante cancela, o se crea otra solicitud para la misma versión y el mismo firmante |
| `PENDING` o `IN_PROGRESS` | `EXPIRED` | Vence `expiresAt` (§3.7) |

Reglas:
- Solo se firma una versión **cerrada**: la versión no cambia después de crear la solicitud y su hash debe coincidir al servirla.
- Firmar de nuevo crea otra solicitud y anula la anterior. Si cambia el documento, la nueva solicitud apunta a la nueva versión.
- Varios firmantes son varias solicitudes en secuencia. Cada una parte de la versión que produjo la firma anterior. Solo la última puede usar la firma de certificación (`certificationSignature`).

### 3.2 Endpoints

**Autenticados con el JWT de Cognito** (ADR-015), en el contrato OpenAPI de `platform-security`:

| Operación | Quién | Descripción |
| :-------- | :---- | :---------- |
| `POST /v1/signature-requests` | Usuario o API (`client_credentials`) con scope `smr-platform-security/signature-requests:create` | Crea la solicitud. Exige `Idempotency-Key` (ADR-009) |
| `GET /v1/signature-requests/{signatureRequestId}` | Firmante, solicitante o scope `signature-requests:read` | Estado de la solicitud |
| `POST /v1/signature-requests/{signatureRequestId}/start` | **Solo el firmante esperado** (la persona del token) | Emite un `param_token` nuevo, anula el anterior y devuelve el `param` en Base64 listo para `startSignature` |
| `POST /v1/signature-requests/{signatureRequestId}/cancel` | Firmante o solicitante | Pasa a `CANCELLED` (lo llama el frontend en `signatureCancel`) |

**Del componente local**, **sin JWT**. Son las únicas rutas de la API que el gateway deja pasar sin token:

| Operación | Token | Descripción |
| :-------- | :---- | :---------- |
| `POST /v1/signature-callbacks/params` | `param_token` (formulario) | Canjea el token, pasa a `IN_PROGRESS` y devuelve los parámetros en Base64 |
| `GET /v1/signature-callbacks/documents/{downloadToken}` | En la ruta | Entrega la versión exacta de la solicitud (`application/pdf`) |
| `POST /v1/signature-callbacks/signed-documents/{uploadToken}` | En la ruta | Recibe `signed_file` una sola vez |

### 3.3 Tokens de la sesión de firma

- **Tres tokens, todos emitidos por el backend:** `param_token`, `downloadToken` y `uploadToken`. Cada uno tiene 256 bits aleatorios (`SecureRandom`, Base64url).
- **Solo se guarda el hash SHA-256** de cada token, ligado a la solicitud.
- **Vigencia corta**, configurable con un tope de 10 minutos y nunca mayor que `expiresAt`.
- **`param_token` y `uploadToken` son de un solo uso.** Se consumen con una actualización condicional en la misma transacción que el cambio de estado.
- **`downloadToken`** sirve solo mientras la solicitud está `IN_PROGRESS`.
- **El backend arma todas las URL** (`documentToSign`, `uploadDocumentSigned`, `imageToStamp`) a partir de su URL pública configurada. Nunca usa datos enviados por el cliente.
- **Respuesta ante un token inválido, vencido o ya usado:** `404` genérico, sin decir cuál de los tres casos ocurrió. Las rutas de `signature-callbacks` tienen límite de peticiones (*rate limiting*).
- **Los tokens nunca se registran en logs.**

### 3.4 Parámetros de firma

| Parámetro | Valor |
| :-------- | :---- |
| `signatureFormat` / `signaturePackaging` | `PAdES` / `enveloped` |
| `signatureLevel` | `T` con la TSA configurada (`webTsa`). Mientras PROCIENCIA no confirme su TSA se usa `B` y el requisito de sello de tiempo (PL-RF-3) queda pendiente |
| `certificateFilter` | `.*FIR.*<DNI>.*`, armado en el backend con el DNI del firmante esperado (lo obtiene del caso de uso público de `person`, según ADR-017 §3.3). El componente solo deja elegir el certificado de firma de esa persona |
| `signatureReason`, `role`, `signatureStyle`, posición | Del perfil de la solicitud |
| `imageToStamp` | URL de un recurso del backend (PNG), no del cliente |
| `bachtOperation` | `false`. La firma por lote (7z) queda fuera del alcance inicial; el agregado la admitiría sin cambiar el contrato |
| `token` | Token de FIRMA PERÚ (§3.6) |

### 3.5 Recepción del documento firmado

Al recibir `signed_file`, en este orden:

1. **Validar el archivo:** tamaño máximo, tipo PDF por su contenido (no por la extensión) y antimalware, con los mismos controles que toda carga de `document`.
2. **Comprobar la integridad:** la firma PAdES se agrega como actualización incremental, así que los bytes originales deben ser un prefijo del archivo firmado. Si no lo son, el documento fue alterado.
3. **Comprobar la firma:** el PDF tiene una firma nueva que cubre el documento, y el certificado firmante corresponde al DNI esperado.
4. **Confirmar, en una sola transacción:**
   - se guarda una nueva `DocumentVersion` firmada, enlazada a la versión de origen, con firmante, fecha y hash;
   - la solicitud pasa a `SIGNED` y se consume el `uploadToken`;
   - se escribe `document.signed.v1` en el outbox (ADR-011).
5. **Si falla una comprobación:** la solicitud pasa a `REJECTED` con un código de motivo, no se guarda ninguna versión y se publica `signature-request.failed.v1`.

Una segunda subida con el mismo token encuentra el token consumido y recibe `404`, así que no crea versiones duplicadas.

La validación de la cadena de certificación y de la revocación la hace el componente de FIRMA PERÚ antes de firmar. Hacer esa validación también en el backend, por ejemplo con un servicio de validación de firmas, queda como mejora. Mientras no esté, PL-RF-2 se cumple con la validación del componente y la comprobación del DNI del paso 3.

### 3.6 Token de FIRMA PERÚ y capa anticorrupción

- **Puerto `DigitalSignatureProvider`** en `domain/port`. Su adaptador `FirmaPeruClient` en `*-infrastructure/client/` es la única clase que conoce el protocolo de FIRMA PERÚ.
- **Credenciales** (`client_id`, `client_secret`, `token_url`): en `backend-config`, con el contenido de `fwAuthorization.json` como propiedades, nunca en Git (ADR-007).
- **El token se reutiliza** hasta su vencimiento menos un margen, leyendo `exp` del JWT. Se guarda en memoria en cada instancia, porque pedir un token más por instancia no afecta y así no se comparte el secreto en Redis.
- **Llamada al proveedor:** timeout, circuit breaker y bulkhead propios del módulo `document`. Si FIRMA PERÚ no responde, `start` y `params` responden `503` con `urn:smr:problem:common:dependency-unavailable` (ADR-016) y la solicitud sigue `PENDING`.
- **El token de FIRMA PERÚ solo viaja en la respuesta de `params`** y nunca se registra en logs.

### 3.7 Eventos y expiración

| Evento (exchange `smr.platform-security.events`) | Cuándo | `data`, sin datos personales |
| :------------------------------------------------ | :----- | :--------------------------- |
| `document.signed.v1` | La solicitud pasa a `SIGNED` | `signatureRequestId`, `documentId`, `sourceVersionId`, `signedVersionId`, origen (API, tipo y `id`), `signedAt` |
| `signature-request.failed.v1` | Pasa a `REJECTED`, `CANCELLED` o `EXPIRED` | `signatureRequestId`, `documentId`, origen, estado y código de motivo |

- **Las APIs de origen** reaccionan a estos eventos con su inbox. Por ejemplo, M06 marca el CCP como firmado. Ninguna consulta la tabla de solicitudes.
- **El módulo `notification`** los consume para avisar a las partes (PL-RF-6).
- **La expiración** es una tarea de nivel 1 (ADR-012): marca `EXPIRED` las solicitudes vencidas con actualización condicional y `SKIP LOCKED`.
- **Los contratos de los eventos** se documentan en el AsyncAPI de `platform-security` (ADR-013).

### 3.8 Errores

Códigos de negocio en `urn:smr:problem:platform-security:<code>` (ADR-016):

| Código | Estado HTTP | Caso |
| :----- | :---------- | :--- |
| `signature-request-not-found` | `404` | La solicitud no existe o el usuario no puede verla |
| `signature-request-not-pending` | `409` | Se pide iniciar o cancelar una solicitud que ya terminó |
| `signature-request-expired` | `422` | Se pide iniciar una solicitud vencida |
| `signer-mismatch` | `403` | Quien inicia la firma no es el firmante esperado |
| `document-version-not-signable` | `422` | La versión no está cerrada o su hash no coincide |

Las rutas `signature-callbacks` no usan estos códigos. Responden `404` o `400` genéricos para no dar pistas a quien prueba tokens (§3.3).

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - las URL del componente quedan protegidas sin la sesión del usuario, como pide la guía;
  - cada firma tiene firmante esperado, vigencia, estado y evidencia (hash, versión de origen y versión firmada);
  - las demás APIs se desacoplan del proveedor: piden la firma y reaccionan a un evento;
  - se cumplen PL-RF-1, 4 (con la condición de PDF/A siguiente), 5 y 6, y parcialmente 2 y 3.
- **Riesgos / Compensaciones:**
  - **Rutas públicas:** `signature-callbacks` es una superficie pública; requiere límite de peticiones, tokens cortos y pruebas de seguridad específicas (incluidas en el Ethical Hacking);
  - **Entorno del firmante:** depende de su equipo (Edge o un complemento ClickOnce, DNIe en Linux y macOS, internet). El frontend debe guiar la instalación y mostrar los errores del componente;
  - **Sello de tiempo:** mientras no haya TSA confirmada, la firma es de nivel `B`;
  - **PDF/A:** el documento debe generarse en PDF/A antes de firmarse; lo resuelve quien genera el documento (reportes o plantillas), no la firma;
  - **Datos heredados:** las versiones firmadas de SmartSIG (título con « [F]») se migran como versiones firmadas sin solicitud, marcadas como de origen heredado;
  - **Dependencia del proveedor:** si FIRMA PERÚ cambia su protocolo, solo cambia `FirmaPeruClient`.
- **Verificación:**
  - **ArchUnit:** solo `*-infrastructure/client/firmaperu` conoce el protocolo; el dominio de `document` no depende de clases del proveedor; otros módulos no usan los puertos de `document` (ADR-017).
  - **Pruebas unitarias:** cada transición válida e inválida del agregado; un token usado, vencido o de otra solicitud se rechaza; `certificateFilter` se arma con el DNI del firmante esperado.
  - **Pruebas de integración:** un archivo alterado (sin el original como prefijo) termina en `REJECTED`; una segunda subida responde `404` sin crear versiones; con FIRMA PERÚ caído, `start` responde `503` y la solicitud sigue `PENDING`.
  - **Gateway:** prueba de que solo `/v1/signature-callbacks/**` admite peticiones sin JWT en `platform-security`.
