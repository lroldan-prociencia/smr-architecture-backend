# ADR-028: Documentos como API propia, fuera de M01

- **Estado:** Aceptado (16/12/2026: acordado en la reunión de coordinación de la tarde y aprobado por Óscar; ajusta ADR-017, ADR-018, ADR-020, ADR-021, ADR-022, ADR-024 y ADR-025)
- **Ampliado el 17/12/2026:** §3.5 (carpetas, documentos y enlaces `DocumentLink`), tras revisar `file_link` de SmartSIG; ajusta ADR-025 §3.2, §3.5, §3.6 y §3.9.
- **Ajustado por ADR-029 (aceptado el 21/12/2026):** M01 vuelve a tener rutas sin JWT, solo las de inicio de sesión, código, renovación y recuperación de contraseña (ADR-029 §3.3). Lo de documentos no cambia: siguen solo en M11.
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:** `platform-security` (M01), que deja de tener el módulo `document`; nueva API de documentos **M11 `document-management`** (número y nombre acordados en la reunión del 16/12/2026 por la tarde); APIs que suben o consultan documentos (M01, M02, M03, M06) y el gateway (ADR-022).
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

ADR-017 juntó en `platform-security` (M01) cinco módulos internos: `access`, `person`, `catalog`, `document` y `notification`. Los juntó porque en SmartSIG todos viven en `bytcore` (`core.api` y `storage.api`), no por una razón de diseño. ADR-017 §3.5 dejó criterios para separar un módulo, y su riesgo ya decía que `document` hereda un volumen alto y fallas de seguridad de archivos.

En la reunión de coordinación del 16/12/2026, el equipo (Fernando Ticona) cuestionó que los archivos estén en una API que es de seguridad (usuarios, roles, permisos). Planteó dos preocupaciones:
- el procesamiento de archivos pesados puede afectar a usuarios y roles;
- no está claro si es seguro que el frontend suba directo a S3.

### 1.1 Qué carga tiene realmente `document`

Con el diseño de ADR-025:

| Paso | ¿Pasa por la API? | Costo |
| :-- | :-- | :-- |
| Subida del binario | No: el cliente sube directo al bucket de cuarentena con URL prefirmada | — |
| Descarga del binario | No: URL prefirmada de 5 minutos | — |
| Emitir URL y guardar metadatos | Sí | Una fila y una firma |
| Consulta de acceso a la API dueña | Sí | Una llamada interna por descarga |
| **Validación** (tamaño, tipo por contenido, antimalware, SHA-256) | Sí, en el worker | **Leer cada archivo completo**, hasta 100 MB |
| Firma digital (ADR-018) | Sí | Entrega y recepción del PDF con el componente de FIRMA PERÚ |

Volumen heredado de SmartSIG: 1,51 millones de versiones y 3,19 TiB, con unos 438 GiB más por año. El 94 % son PDF y el 99 % pesa menos de 16 MB; los de hasta 100 MB son excepcionales. **El tamaño de los archivos no justifica por sí solo separar:** los bytes ya no pasan por la API, y la validación costaría lo mismo en cualquier proceso.

### 1.2 Lo que sí distingue a `document`

Los dos criterios de ADR-017 §3.5 que cumple:

1. **Exposición de seguridad distinta.** Es el único módulo de M01 con entradas sin sesión o desde fuera:
   - `/v1/signature-callbacks/**`: el componente de FIRMA PERÚ llama sin JWT, solo con tokens de un solo uso (ADR-018);
   - `/v1/public-documents/**`: documentos `PUBLIC` sin sesión (ADR-025 §3.5);
   - el bucket de cuarentena tiene CORS propio para el frontend, única excepción a «CORS solo en el gateway» (ADR-025 §3.3).

   En M01, una falla o un abuso en esas entradas comparte proceso con usuarios, roles y el maestro de personas.
2. **Escala distinta.** Las subidas y validaciones tienen picos en los cierres de convocatoria; usuarios y roles tienen carga baja y estable. Los bulkheads de ADR-017 acotan los hilos y las conexiones, pero no un error de memoria ni un despliegue fallido, que afectan a todos los módulos a la vez (ADR-017 §4).

## 2. Opciones Evaluadas

1. **Opción A (Elegida): `document` pasa a una API propia, con la firma digital incluida.**
   - Ventajas:
     - las entradas públicas quedan fuera del proceso que guarda usuarios, roles y datos personales;
     - escala por separado en los cierres de convocatoria;
     - M01 queda solo con seguridad y datos maestros, como pidió el equipo;
     - el diseño de ADR-025 y ADR-018 no cambia, solo su dueño.
   - Desventajas: un despliegue, un esquema y un contrato más; la firma necesita el DNI del firmante, que ahora se pide a M01 por REST.
2. **Opción B: dejar `document` en M01, pero con el worker de validación desplegado aparte.**
   - Ventajas: aísla la carga de la validación sin una API nueva.
   - Desventajas: no aísla las entradas públicas ni los callbacks de FIRMA PERÚ, y no resuelve la mezcla de responsabilidades en M01.
3. **Opción C: dejarlo como está (ADR-017).**
   - Desventaja: no atiende ninguno de los dos criterios cumplidos.
4. **Opción D: separar también `notification`.**
   - No se adopta ahora: no tiene entradas públicas ni picos que afecten a M01; sus fallas ya se aíslan con sus colas y su DLQ. Sigue sujeta a ADR-017 §3.5.

## 3. Decisión Tomada

### 3.1 Nueva API de documentos

| Elemento | Valor |
| :-- | :-- |
| Módulo | **M11** |
| Nombre técnico (`<api>`) | `document-management` |
| Responsabilidad | Documentos y versiones (`Document`, `DocumentVersion`, `DocumentType`), almacenamiento en S3 y validación (ADR-025), y firma digital con FIRMA PERÚ (`SignatureRequest`, ADR-018) |
| Esquema (propuesta al DBA) | `ssg_documents` |
| Exchange de eventos | `smr.document-management.events` (ADR-010) |
| Colas | `smr.document-management.<purpose>`, por ejemplo `smr.document-management.tasks` para la validación |
| Scopes | `smr-document-management/<resource>:<action>` (ADR-015) |
| Problemas de negocio | `urn:smr:problem:document-management:<code>` (ADR-016) |
| Gateway | `/document-management/v1/...`; se publican sus operaciones no internas (ADR-022) |

- **Despliegues separados:** la API (emitir URL, metadatos, consultas, firma) y el worker de validación, que lee los archivos completos, escalan por separado. El worker escala con la cola de validación.
- **Las rutas sin JWT** (`/v1/signature-callbacks/**` y `/v1/public-documents/**`) quedan solo en esta API, con límite de peticiones en el gateway y en la API.

### 3.2 Lo que cambia en M01

- `platform-security` queda con `access`, `person`, `catalog` y `notification`.
- M01 deja de tener rutas sin JWT.
- **Los documentos de M01** (por ejemplo, los de una persona) dejan de ser «documentos sin dueño»: M01 pasa a ser una API dueña más, con dueño `platform-security`, e implementa `POST /v1/document-access-decisions` como las demás (ADR-025 §3.6). Así **todos los documentos tienen dueño**, salvo los `PUBLIC` sin agregado (por ejemplo, bases del portal) y los que genera la propia API de documentos (ZIP temporales), que siguen las reglas por `DocumentType`.
- **La firma necesita el DNI del firmante** (ADR-018 §3.4): la API de documentos lo pide a M01 por una operación interna (`x-smr-internal`, `client_credentials`) al iniciar la firma. No lo guarda ni lo pone en caché, ni en eventos ni en logs (ADR-004, ADR-013).
- **`notification`**, si adjunta un documento, lo pide a la API de documentos por su contrato, como cualquier otra API.

### 3.3 Lo que se traspasa sin cambios

- **ADR-025** completo: buckets, cuarentena, subida con URL prefirmada, validación, descarga, consulta de acceso a la API dueña, enlaces estables, históricos, ciclo de vida y desarrollo. Donde dice `document` de `platform-security`, ahora es la API de documentos: el puerto `DocumentStorage` vive en `document-management-infrastructure` y la cola de validación es `smr.document-management.tasks`.
- **ADR-018** completo: el agregado `SignatureRequest`, los callbacks y los tokens de un solo uso, con los eventos `document.signed.v1` y los de la solicitud en `smr.document-management.events`.
- **ADR-020 §3.5 (ajustado por ADR-025):** los metadatos de `file_header`, `file_version` y `file_link` se migran a `ssg_documents`, no a `ssg_security`, con el modelo de §3.5.

### 3.4 Subida desde el frontend: por qué es segura

Se mantiene la subida directa desde el frontend con URL prefirmada (ADR-025 §3.3). La URL muestra el nombre del bucket y una clave opaca, pero no contiene credenciales y sirve **solo para subir ese objeto**. Los controles:

| Control | Qué evita |
| :-- | :-- |
| Para pedir la URL hay que estar autenticado y pasar la regla de negocio de la API dueña (por ejemplo, M02 verifica que la postulación sea del postulante y esté en `DRAFT`) | Que alguien suba a un agregado ajeno |
| La URL vence en 15 minutos y sirve para una sola clave, generada por el backend | Que se reutilice o que el cliente elija ruta o nombre |
| El tamaño y el tipo de contenido van firmados en la URL; S3 rechaza lo que no coincida | Subir más de lo declarado |
| El destino es el bucket de cuarentena: privado, sin lectura para nadie salvo el worker, con borrado automático a las 24 horas | Que lo subido se use o se comparta antes de validarse |
| CORS del bucket solo para el origen del frontend y solo `PUT` | Subidas desde otros sitios |
| El worker valida el tipo real por su contenido, lo pasa por antimalware (GuardDuty Malware Protection para S3 o ClamAV) y calcula el SHA-256; recién entonces lo copia al bucket definitivo como `AVAILABLE` | Archivos maliciosos o disfrazados |
| Si la API dueña necesita revisar el contenido, lo hace al recibir `document.available.v1`, leyendo el archivo por la operación interna | Que una regla de contenido dependa del cliente |
| Los archivos que genera el backend (ficha PDF, actas, documento firmado de FIRMA PERÚ) los sube el backend; nunca pasan por el frontend | Que el cliente altere un documento oficial |

Subir pasando por el backend no agrega seguridad: igual hay que validar el archivo, y además ocupa el tamaño máximo del gateway, la memoria y los hilos de la API (ADR-025 §2.2). En SmartSIG no hay antimalware: el control depende del antivirus de cada equipo.

### 3.5 Carpetas, documentos y enlaces (agregado el 17/12/2026; ajusta ADR-025 §3.2, §3.5, §3.6 y §3.9)

**Cómo funciona SmartSIG** (base local y `FileMapper`/`FileService` de `storage.api`, revisado el 17/12/2026):

- `file_header` es una **carpeta**, no un archivo: agrupa los adjuntos de un proceso. De las carpetas con archivos, 708 778 tienen uno y 262 460 tienen varios (943 881 archivos). Hay 976 946 carpetas vacías.
- Cada `file_version` es casi siempre un **archivo distinto**: solo 16 filas son versiones de otra (`id_file_prev`/`id_file_next`, usadas por la firma).
- `file_link` (`id_fileheader`, `id_file`, `id_filetype` opcional; 71 558 filas) es un **direccionamiento virtual**: muestra en otra carpeta un archivo que ya existe, sin copiarlo. El proceso que lo recibe ve esos archivos y sube los suyos a su propia carpeta, sin tocar los originales. `id_filetype` permite mostrar el archivo con otro tipo en el destino (3 945 enlaces).
  - Se enlaza un archivo o toda una carpeta, incluidos los enlaces que esa carpeta ya tenía. Es una **foto**: lo que se suba después a la carpeta de origen no aparece en el destino.
  - 33 119 carpetas reciben enlaces; 31 206 de ellas no tienen archivos propios. 10 740 archivos se ven en más de un proceso, uno en 76.
  - Borrar un archivo borra sus enlaces: desaparece en silencio de todos los procesos que lo veían.

**Decisión en SMR:**

1. **Un `Document` es un archivo** con sus versiones (`DocumentVersion`), no una carpeta. En la migración, cada `file_version` sin `id_file_prev` es un `Document`, y las cadenas de versiones reales quedan como versiones de ese documento.
2. **La carpeta la reemplaza el dueño** (`DocumentOwner`: API, agregado e id). Los adjuntos de una postulación son los documentos cuyo dueño es esa `Submission`; no existe una entidad «carpeta». Cada `Document` migrado guarda el `id_fileheader` de origen (`legacy_folder_id`) para que los módulos traduzcan sus referencias.
3. **El enlace es `DocumentLink`**: una versión de un documento se muestra en otro agregado (el destino: API, agregado e id), sin copiar el binario y sin cambiar el dueño. Opcionalmente indica con qué `DocumentType` se muestra en el destino.
   - **Apunta a una versión concreta**, no al documento: es una foto, como en SmartSIG. Si después el dueño agrega una versión (por ejemplo, la firmada), el destino sigue viendo la que enlazó, hasta que la API destino enlace la nueva.
   - **Enlazar todos los documentos de un dueño** crea un enlace por cada versión `AVAILABLE` vigente en ese momento, incluidas las que el dueño recibió por enlace; cada enlace apunta a la versión original, no a otro enlace.
   - **Quién lo crea:** la API destino, por una operación interna de M11 (`x-smr-internal`, `client_credentials`). M11 pregunta a la API dueña del documento si permite enlazarlo a ese destino, con la misma consulta de acceso y la acción `LINK` (ADR-025 §3.6). Si la dueña no responde: `503`; nunca se enlaza por defecto.
   - **Quién decide el acceso por un enlace:** la API destino, con la consulta de acceso de siempre sobre su agregado. La descarga por enlace usa el id del enlace (`GET /v1/document-links/{documentLinkId}/download-url`), así M11 sabe a qué API preguntar. Por la ruta del documento, la que decide sigue siendo la API dueña.
   - **Quitar un enlace** no toca el documento. **Borrar** (lógicamente) una versión enlazada en otro agregado se rechaza con `422` (`document-version-linked`): primero la API destino quita su enlace. Así nada desaparece en silencio, como pasa en SmartSIG.
4. **Migración:** `file_link` → `DocumentLink`. El destino se resuelve con el módulo que referencia la carpeta destino. Las carpetas vacías no se migran; las 31 206 que solo tienen enlaces se migran como enlaces de su agregado destino.

## 4. Consecuencias y Reglas Derivadas

- **Positivas:**
  - las entradas públicas y los callbacks de FIRMA PERÚ quedan aislados de usuarios, roles y datos personales;
  - la validación escala sola en los cierres de convocatoria;
  - M01 queda con una responsabilidad clara;
  - todos los documentos tienen una API dueña que decide su acceso.
- **Riesgos / Compensaciones:**
  - un despliegue, un esquema y un contrato más;
  - la firma depende de M01 para obtener el DNI: si M01 no responde, no se puede iniciar una firma (`503 dependency-unavailable`, ADR-016), pero las firmas en curso siguen;
  - el DNI viaja entre APIs por la red interna: nunca se guarda ni se registra en la API de documentos.
- **Reglas que cambian (al aceptarse):**
  - ADR-017 §3.1: `document` sale de la tabla de módulos de `platform-security`; §3.3 y §3.4 dejan de mencionarlo como módulo interno.
  - ADR-018 y ADR-025: el dueño pasa a ser la API de documentos, con su exchange, colas, scopes y problemas. En concreto:
    - el scope `smr-platform-security/signature-requests:create` pasa a `smr-document-management/signature-requests:create`;
    - los eventos de documentos y de firma salen de `smr.platform-security.events` a `smr.document-management.events`;
    - la cola de validación `smr.platform-security.tasks` pasa a `smr.document-management.tasks`.
  - ADR-020 §3.5: los metadatos de archivos se migran a `ssg_documents`. En `docs/migracion/`, `file_header` y `file_version` salen de la especificación de M01 (`m01-platform-security.md`) a la de M11.
  - ADR-021 (pago a evaluadores): el PDF del listado va a la API de documentos, no a `document` de M01.
  - ADR-022:
    - las rutas sin token pasan de `/platform-security/v1/signature-callbacks/**` a `/document-management/v1/signature-callbacks/**`, y se agrega `/document-management/v1/public-documents/**` (ADR-025 §3.5);
    - M11 se suma a las APIs publicadas en el gateway, que hoy son M01 a M09.
  - ADR-024: la descarga de documentos deja de ser de `document` (M01).
  - `api-openapi.md`: la lista de rutas sin token incluye `/v1/public-documents/**` además de `/v1/signature-callbacks/**`.
  - `adr-resumen.md`: las filas de ADR-017, ADR-018 y ADR-025 dejan de ubicar `document` en M01.
  - `mapa-contextos.md`: nueva fila de la API de documentos; la fila de M01 deja de incluir documentos y firma.
  - `glosario.md`: los términos de documentos y firma pasan de §1.2 (M01) a una sección propia.
  - `/solicitud-dba` para `ssg_documents` al aprobarse este ADR, y entregar a Oswaldo (DBA) su script referencial junto con el de `ssg_audit` (ADR-026), como se acordó en la reunión.
- **Verificación:**
  - **ArchUnit en M01:** ningún paquete `document` ni dependencia del SDK de S3.
  - **Gateway:** M01 no admite peticiones sin JWT; en la API de documentos solo `/v1/signature-callbacks/**` y `/v1/public-documents/**` las admiten.
  - **Prueba de integración de la subida** (LocalStack con Testcontainers): una subida con más bytes o con otro tipo de contenido que los firmados es rechazada por S3; un objeto en cuarentena no se puede descargar.
  - **Prueba de integración de la firma:** con M01 caído, iniciar una firma responde `503` y el DNI no aparece en logs ni en la base de datos de la API de documentos.
  - **`*-contract-tests`:** `POST /v1/document-access-decisions` de M01 cumple el mismo contrato que el de las demás APIs dueñas, incluida la acción `LINK`.
  - **Enlaces (§3.5):**
    - crear un enlace con la API dueña caída responde `503`, y con su negativa, `403`;
    - la descarga por enlace consulta a la API destino, no a la dueña;
    - borrar una versión enlazada responde `422` `document-version-linked`;
    - una versión nueva del documento no cambia lo que ve el destino.

## 5. Pendientes

- ~~Confirmar el nombre y el número de módulo~~: acordados en la reunión del 16/12/2026 por la tarde (M11 `document-management`; M0 `audit-monitoring` para la auditoría, ADR-026). En esa reunión Óscar dio por cerrada la separación y pidió avanzar M01 y M11 en paralelo; falta la aprobación formal de este ADR.
- Aprobación del Tech Lead y, al aceptarse, las reglas de §4.
- Con infraestructura:
  - **Antimalware:** GuardDuty Malware Protection para S3 o ClamAV. Como no hay Lambda (infraestructura, 16/12/2026), con GuardDuty el worker lee el resultado de la etiqueta del objeto antes de dejar la versión `AVAILABLE`, sin funciones intermedias; con ClamAV, el análisis va dentro del worker y su contenedor necesita más memoria.
  - **Escalado del worker:** en qué plataforma corre y con qué métrica de la cola de validación escala (mensajes listos o antigüedad).
  - **Permisos de AWS:** los dos buckets, la clave KMS y el CORS del bucket de cuarentena pasan del rol de M01 al de M11.
  - **Cognito:** cliente `client_credentials` propio de M11, con el scope de la operación interna de M01 que da el DNI del firmante.
- **Contrato con M01:** definir en el contrato de M01 la operación interna (`x-smr-internal`) que entrega el DNI del firmante (§3.2). Como M01 y M11 se desarrollan en paralelo, se acuerda al inicio de ambos.
