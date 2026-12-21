# ADR-025: Almacenamiento de archivos en `document`: S3 privado, URL prefirmadas, autorización del módulo dueño y enlaces estables

- **Estado:** Aceptado
- **Ajustado por ADR-028 (16/12/2026):** el dueño de todo lo descrito aquí pasa a M11 `document-management` sin cambios de diseño (puerto `DocumentStorage` en `document-management-infrastructure`, cola `smr.document-management.tasks`, esquema `ssg_documents`). M01 pasa a ser una API dueña más e implementa `POST /v1/document-access-decisions`.
- **Ajustado por ADR-028 §3.5 (17/12/2026):** `file_header` de SmartSIG es una carpeta y cada `file_version` un archivo, así que un `Document` es un archivo con sus versiones y la carpeta la reemplaza el dueño (§3.2). Se agrega `DocumentLink`: una versión enlazada a otro agregado sin copiarla (antes `file_link`). Por un enlace, el acceso lo decide la API destino (`GET /v1/document-links/{documentLinkId}/download-url`), y crearlo exige que la API dueña lo permita con la acción `LINK` (§3.5 y §3.6). Borrar una versión enlazada se rechaza con `422` (§3.9).
- **Fecha:** 2026-12-16
- **Contexto / Módulo afectado:** `platform-security` (M01), módulo interno `document`:
  - `*-domain` y `*-application`: `Document`, `DocumentVersion`, estados, puertos `DocumentStorage`, `MalwareScanner` y `DocumentAccessPolicy`;
  - `*-infrastructure`: adaptador S3, validación de contenido, antimalware y cliente de la consulta de acceso a las APIs dueñas;
  - `*-api`: contrato de documentos y operaciones internas.

  Además, toda API que tenga documentos propios (M02 a M09): guarda solo el `documentId` y expone la consulta interna de acceso. Ajusta ADR-020 §3.5 (los binarios históricos se copian a S3).
- **Responsables:** Equipo Arquitectura Backend

## 1. Contexto y Problema

SMR necesita guardar los archivos que suben los usuarios (adjuntos de postulaciones, informes, comprobantes) y los que generan las APIs (ficha de postulación en PDF, actas, documentos firmados con FIRMA PERÚ). ADR-017 ubica archivos, versiones y firma en el módulo `document` de `platform-security` y dejó el almacenamiento de los binarios para este diseño. ADR-020 §3.5 decidió migrar solo los metadatos y apuntar al mismo almacenamiento del legado.

### 1.1 Cómo lo hace SmartSIG

- `storage.api` escribe en una carpeta del disco (`application.config.upload-dir`), que en producción es el EFS `siglima_dir_upload_prod` (3,19 TiB, 96 % en acceso poco frecuente). Cada binario se llama `<id_file>.<ext>`, dentro de la carpeta de `file_version.path` o de la carpeta por defecto. La base solo guarda los metadatos (`file_header`, `file_version`).
- Volumen medido en la base local (`file_version`; el tamaño solo se registra desde 2023):

  | Dato | Valor |
  | :-- | :-- |
  | Versiones de archivo | 1,65 millones |
  | Crecimiento en 2026 | 373 mil versiones, unos 438 GiB al año |
  | PDF | 94 % de las versiones; mediana 0,29 MB; el 99 % pesa menos de 16 MB |
  | Archivos grandes | videos, `.mat`, `.pptx`, `.zip`, `.rar`, de hasta 100 MB |
  | Marcados como públicos | 4 |

- Controles: límite de 100 MB por archivo y 215 MB por petición; el tipo se deduce de la extensión del nombre; no hay antimalware.
- **Fallas de seguridad** (se reportan a PROCIENCIA en la lista de riesgos de SmartSIG):
  - el gateway deja `/api/storage/**` en `permitAll`;
  - `download?uri=` lee cualquier ruta del servidor y `explorer?path=` lista cualquier carpeta;
  - los `idfile` son correlativos, así que cualquiera puede abrir adjuntos de cualquier postulación sin iniciar sesión, aunque no sean públicos (CV, documentos de identidad);
  - el EFS tiene el puerto NFS abierto a internet y puntos de acceso que dan la raíz sin restricción.

### 1.2 Enlaces a archivos dentro de otros documentos

La ficha de postulación en PDF (`FichaPosPdfBll` y `FormatoPdfBll` de `convocatoria.api`) incluye un enlace por cada adjunto de la postulación: `https://apisig.prociencia.gob.pe/api/storage/view?idfile=<n>`. En seis fichas de ejemplo hay de 18 a 63 enlaces de este tipo. El mismo enlace se guarda dentro de textos enriquecidos de la base: bases y foro de consultas del portal de fondos, y respuestas a consultas. Los especialistas de la SUSB, los evaluadores y los panelistas abren esos adjuntos desde la ficha para validar lo que declaró el postulante, así que los enlaces deben seguir funcionando, también los de las fichas históricas.

### 1.3 Restricciones

- No hay AWS en desarrollo ni en pruebas (ADR-015).
- El gateway tiene tamaño máximo de petición y CORS solo en él (ADR-022).
- `document` tiene bulkheads y pools propios (ADR-017).
- FIRMA PERÚ necesita el hash de la versión y los mismos controles de carga (ADR-018).
- Las descargas de archivos con datos personales se registran como accesos (ADR-024).
- Solo DML en la base; las tablas las crea el DBA (ADR-003).

## 2. Opciones Evaluadas

### 2.1 Dónde se guardan los binarios nuevos

1. **Opción A (Elegida): S3 privado por ambiente.** SMR ya está en AWS (Cognito, CloudWatch). Escala sin servidores de archivos, permite URL prefirmadas, ciclos de vida y clases de almacenamiento por uso, y no obliga a montar NFS en los contenedores.
2. **Opción B: un sistema de archivos compartido (EFS) como SmartSIG.** Descartada: obliga a montar NFS en cada contenedor, todos los bytes pasan por la API y no hay URL prefirmadas.
3. **Opción C: el binario en PostgreSQL (`bytea`).** Descartada: con unos 438 GiB al año, haría crecer la base, los respaldos y la migración, que es lo que ya pasa en SmartSIG con la auditoría.

### 2.2 Cómo se sube

1. **Opción A (Elegida): URL prefirmada hacia una zona de cuarentena y validación asíncrona.** Los archivos de hasta 100 MB no pasan por el gateway ni ocupan hilos de la API.
2. **Opción B: `multipart` a través de la API**, como SmartSIG. Descartada: el tamaño máximo del gateway, la memoria y los hilos de la API limitan los archivos grandes, y los picos de cierre de convocatoria cargarían a `platform-security`.

### 2.3 Quién decide si alguien puede ver un documento

1. **Opción A (Elegida): la API dueña del negocio, por una consulta interna.** Solo M02 sabe que un evaluador está asignado a una postulación. La regla queda donde está el negocio y siempre al día.
2. **Opción B: permisos copiados en `document`**, alimentados por eventos de cada API. Descartada: duplica reglas de negocio en M01 y se desfasa cuando se reasigna un evaluador.

### 2.4 Binarios históricos

1. **Opción A (Elegida): copiar una sola vez del EFS a S3** antes del corte, con una pasada final en el corte. Queda un solo almacenamiento y un solo adaptador, y se puede apagar el EFS con su exposición NFS.
2. **Opción B: dejar el EFS en solo lectura** con un segundo adaptador en `document`. Descartada: arrastra NFS, montajes en los contenedores y dos formas de leer.

## 3. Decisión Tomada

### 3.1 Almacenamiento

- Dos buckets S3 por ambiente, ambos privados, con bloqueo de acceso público, cifrado SSE-KMS y versionado de S3 activado:
  - **cuarentena** (`smr-documents-quarantine-<env>`): solo recibe subidas; regla de ciclo de vida que borra lo que tenga más de 24 horas;
  - **definitivo** (`smr-documents-<env>`): clase *Intelligent-Tiering*, porque la mayoría de los archivos se lee poco después de su proceso.
- Clave del objeto definitivo: `documents/<documentId>/<documentVersionId>`, opaca. Nunca lleva el nombre del archivo ni datos personales.
- Los nombres de los buckets, la región y la clave KMS van en `@ConfigurationProperties` validadas, con valores en `backend-config`. Las credenciales salen del rol del contenedor, no de archivos.
- El adaptador S3 vive en `platform-security-infrastructure` detrás del puerto `DocumentStorage` (emitir URL de subida y de descarga, leer, copiar y borrar). Lleva timeout, reintentos solo en operaciones idempotentes y el bulkhead de `document` (ADR-017).

### 3.2 Modelo

- `Document`: identificador UUID, tipo (`DocumentType`), dueño y visibilidad.
  - **Dueño** (`DocumentOwner`): API, tipo de agregado e id; por ejemplo `contest-submission-evaluation`, `Submission`, `<submissionId>`. Va vacío en los documentos propios de M01.
  - **Visibilidad**: `PRIVATE` (por defecto) o `PUBLIC`. Solo los documentos `PUBLIC` se abren sin sesión: bases y adjuntos del portal de fondos.
- `DocumentVersion`: UUID, estado, nombre original, tipo de contenido detectado, tamaño, SHA-256, clave del objeto, `legacy_id` y quién la subió. Las versiones no se modifican: una corrección es una versión nueva.
- Estado de la versión (`DocumentVersionStatus`): `PENDING_UPLOAD` → `SCANNING` → `AVAILABLE` o `REJECTED`; y `DELETED` (borrado lógico).
- `DocumentType` define el tamaño máximo (30 MB por defecto, hasta 100 MB en los tipos que lo necesiten) y los tipos de contenido permitidos (PDF por defecto).
- Las demás APIs guardan solo el `documentId`.

### 3.3 Subida

1. **Documentos con dueño:** se piden siempre a la API dueña, que aplica su regla de negocio. Por ejemplo, M02 comprueba que la postulación esté en `DRAFT` y sea del postulante.
2. **Pedir la URL:** la API dueña pide a `document` un espacio de subida por una operación interna (`x-smr-internal`, `client_credentials`, `Idempotency-Key`). `document` crea la versión en `PENDING_UPLOAD` y devuelve una URL prefirmada `PUT` hacia la cuarentena, válida 15 minutos, con el tamaño y el tipo declarados. Los documentos sin dueño (los de M01) se piden directo a `document`.
3. **Subir:** el cliente sube directo a S3. El bucket de cuarentena tiene CORS solo para el origen del frontend y solo para `PUT`: es la única excepción a «CORS solo en el gateway» (ADR-022).
4. **Confirmar:** el cliente confirma la subida a `document`. La versión pasa a `SCANNING` y una tarea en `smr.platform-security.tasks` (outbox, ADR-011) la valida.
5. **Archivos que genera una API** (ficha PDF, actas): siguen el mismo flujo con `client_credentials`.

### 3.4 Validación

El worker de `document` (inbox, ADR-010) lee el objeto de la cuarentena por *streaming* y:

- comprueba el tamaño contra el `DocumentType`;
- detecta el tipo por el contenido del archivo (*magic bytes*), no por la extensión, y lo compara con los permitidos;
- lo pasa por el puerto `MalwareScanner`; el producto (GuardDuty Malware Protection para S3 o ClamAV) lo elige infraestructura;
- calcula el SHA-256.

Si todo pasa, copia el objeto a su clave definitiva, borra el de cuarentena, deja la versión `AVAILABLE` y publica `document.available.v1`. Si algo falla, la deja `REJECTED` con un motivo tipado y publica `document.rejected.v1`. Los eventos llevan `documentId`, `documentVersionId` y el dueño; nunca el nombre del archivo ni datos personales (ADR-013). La API dueña consume el evento para enlazar el documento a su agregado o avisar al usuario.

### 3.5 Descarga y autorización

- `GET /v1/documents/{documentId}/download-url` (última versión `AVAILABLE`) y `GET /v1/documents/{documentId}/versions/{documentVersionId}/download-url` devuelven una URL prefirmada `GET` de 5 minutos, con `Content-Disposition: attachment` y el nombre original.
- Antes de emitirla, `document` decide así:
  - sin dueño: sus propias reglas por `DocumentType`, rol y quién la subió;
  - con dueño: la consulta interna de acceso a la API dueña (§3.6).
- Si la API dueña no responde, la respuesta es `503 dependency-unavailable` (ADR-016): nunca se concede el acceso por defecto.
- Las operaciones de descarga llevan `x-smr-export` y quedan en el registro de accesos (ADR-024), con `documentId` y sin el nombre del archivo.
- `GET /v1/public-documents/{documentId}/download-url` no pide token y solo responde para documentos `PUBLIC`. Para un documento privado responde `404`, para no revelar que existe. Lleva límite por IP en el gateway.
- La descarga de varios archivos en un ZIP es una tarea asíncrona que deja un documento temporal con vencimiento. No se arma en línea.

### 3.6 Consulta de acceso a la API dueña

Cada API que tenga documentos propios expone una operación interna (`x-smr-internal`, `client_credentials`, no publicada en el gateway):

```
POST /v1/document-access-decisions
{ "ownerType": "Submission", "ownerId": "<uuid>", "action": "READ",
  "subject": "<sub del usuario>", "groups": ["smr-..."] }
→ 200 { "allowed": true | false }
```

`document` la llama con timeout, circuit breaker y bulkhead propios. No guarda la respuesta en caché, para que una reasignación se aplique al instante.

> **Ajuste de ADR-028 §3.5:** `action` admite además `LINK` (con la API, el agregado y el id del destino), con la que la API dueña permite o no que un documento suyo se enlace a otro agregado. La descarga por un enlace se decide con esta misma consulta, pero en la API destino y sobre su agregado.

**Caso de referencia (M02, adjuntos y ficha de una postulación):**

| Quién | Ve los documentos de la postulación cuando | Cómo lo comprueba M02 |
| :-- | :-- | :-- |
| Especialista de la SUSB | Tiene el rol de especialista. Ve los de todas las convocatorias, como hoy | Grupo de Cognito del token. La asignación por convocatoria (hoy `conv_especialista`) es solo dato de contacto y de reportes, no permiso |
| Evaluador y dirimente | Tiene una `Evaluation` de esa postulación que no está `REASSIGNED`. Ve los documentos desde la asignación, antes de la declaración jurada de conflicto de interés, porque los necesita para responderla | Su `Evaluation` (hoy `postulante_evaluador`) |
| Panelista | La postulación está en su panel y no declaró conflicto de interés para ella | `PanelSubmission` y `PanelistReview` |
| Postulante y su equipo | Es su postulación | `Submission` |

Al declarar conflicto o ser reasignado, el evaluador pierde el acceso desde ese momento.

### 3.7 Enlaces estables dentro de documentos

- Un PDF o un texto enriquecido nunca lleva una URL prefirmada (vence) ni la clave del bucket. Lleva un enlace permanente a una ruta del frontend de SMR con el `documentId`. La base del enlace va en configuración (`smr.document.link-base-url`); la forma de la ruta la define el frontend.
- Al abrirlo, el usuario inicia sesión si hace falta, el frontend pide la URL de descarga (§3.5) y el acceso se decide en ese momento. El enlace no vence, pero solo lo abre quien tiene permiso.

### 3.8 Archivos históricos (ajusta ADR-020 §3.5)

- **Copia:** los binarios del EFS se copian una sola vez al bucket definitivo con AWS DataSync, con la clave `legacy/<ruta relativa>/<id_file>.<ext>`. Es una conversión directa desde `path` e `id_file`, sin renombrar 1,65 millones de objetos.
  - Una copia completa antes del corte y una pasada incremental en el corte, con SmartSIG ya en solo lectura.
  - Los ensayos de migración (ADR-020 §3.6) la repiten.
- **Metadatos:** `DocumentVersion` guarda esa clave, `legacy_id` = `id_file` y estado `AVAILABLE`. Los históricos no se vuelven a pasar por el antimalware en la migración: se marcan con su origen legado, y el examen de lo histórico queda como decisión de infraestructura.
- **Conciliación** de cada ensayo:
  - archivos en el EFS contra objetos en S3;
  - versiones sin binario;
  - una muestra de SHA-256 y de archivos abiertos desde SMR.
- **Después del corte**, el EFS queda en solo lectura hasta que la conciliación final se aprueba. Luego se retira según lo que decida PROCIENCIA (su respaldo se conserva con el archivo de SmartSIG).
- **Enlaces históricos en PDF:** las fichas ya generadas no se pueden reescribir (PDF cerrados, algunos firmados). El dominio `apisig.prociencia.gob.pe` redirige solo `/api/storage/view` y `/api/storage/download` con `idfile` a la ruta del frontend de SMR para documentos legados.
  - El frontend pide `GET /v1/documents/by-legacy-id/{legacyId}/download-url`, que sigue las mismas reglas de §3.5 y §3.6.
  - Ahora pide sesión, salvo que el documento sea `PUBLIC`: así se cierra el acceso abierto de hoy.
  - Las demás rutas de `apisig` no se redirigen.
- **Enlaces históricos en textos enriquecidos** (bases, foro y respuestas a consultas): se reescriben al formato de §3.7 en la transformación de la especificación de migración de M02.

### 3.9 Ciclo de vida

- **Borrado:** el borrado de una versión es lógico (`DELETED`) y no borra el objeto.
- **Conservación:** el plazo por `DocumentType` y el borrado físico al vencer quedan pendientes (normas de archivo, con PROCIENCIA). Hasta entonces no se borra nada.
- **Subidas no confirmadas:** las versiones en `PENDING_UPLOAD` con más de 24 horas pasan a `REJECTED` con una tarea de nivel 1 (ADR-012), en línea con la regla de ciclo de vida de la cuarentena.

### 3.10 Desarrollo y pruebas

- Sin cuenta de AWS (ADR-015). En desarrollo y en las pruebas de integración se usa un contenedor compatible con la API de S3 (por ejemplo, LocalStack con Testcontainers) y un doble del `MalwareScanner`.
- Las pruebas unitarias usan dobles de `DocumentStorage` y `DocumentAccessPolicy`.

## 4. Consecuencias y Reglas Derivadas

### 4.1 Positivas

- Se cierran las fallas de SmartSIG: nada se abre sin sesión salvo lo `PUBLIC`, no hay rutas del servidor en los parámetros y los identificadores no son correlativos.
- Los archivos grandes no pasan por el gateway ni por la API. Los picos de cierre de convocatoria los absorbe S3.
- El acceso a cada adjunto se decide con la regla vigente de la API dueña y queda en el registro de accesos (ADR-024), algo que hoy no existe.
- Los enlaces de las fichas, nuevos e históricos, siguen funcionando.
- Un solo almacenamiento: se apaga el EFS y su exposición NFS.

### 4.2 Riesgos y compensaciones

- **Dependencia de la API dueña:** cada descarga de un documento con dueño depende de la consulta de acceso. Por eso lleva timeout corto, circuit breaker y bulkhead, y una ficha con 63 adjuntos genera una consulta por cada clic, no por cada enlace.
- **Copia de los históricos:** la copia de 3,19 TiB necesita ensayo, tiempo de transferencia y conciliación, y que infraestructura prepare DataSync y la red hacia el EFS.
- **Excepción de CORS:** el bucket de cuarentena tiene CORS propio, fuera del gateway.
- **Contrato con el frontend:** el redireccionamiento del dominio `apisig` y la ruta de enlaces del frontend deben acordarse con el frontend y con infraestructura.
- **Tablas:** las tablas de `document` se piden al DBA con `/solicitud-dba`.

### 4.3 Verificación

- **ArchUnit:** solo `platform-security-infrastructure` usa el SDK de S3; ninguna otra API lo importa.
- **Pruebas de contrato:**
  - las operaciones de descarga llevan `x-smr-export`;
  - la consulta de acceso y el espacio de subida llevan `x-smr-internal`;
  - `public-documents` responde `404` para un documento privado.
- **Pruebas de integración** (contenedor compatible con S3):
  - un PDF con extensión `.pdf` pero otro contenido queda `REJECTED`;
  - una subida sin confirmar vence;
  - con la API dueña caída, la descarga responde `503`;
  - un evaluador `REASSIGNED` recibe `403`;
  - un `legacy_id` resuelve al documento migrado.
- **Conciliación** de la copia en cada ensayo (§3.8).

### 4.4 Pendientes

- Plazo de conservación por `DocumentType` (PROCIENCIA).
- Producto antimalware y examen de los históricos (infraestructura).
- Ruta de enlaces del frontend y redireccionamiento del dominio `apisig` (frontend e infraestructura).
- Tablas de `document` (`/solicitud-dba`).
