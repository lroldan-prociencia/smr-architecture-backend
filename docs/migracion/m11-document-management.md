# M11 `document-management`: especificación de migración

- **Estado:** Borrador
- **Destino:** esquema `ssg_documents` (ADR-028), pedido al DBA en [`document-management/docs/persistencia/solicitudes-dba.md`](../../document-management/docs/persistencia/solicitudes-dba.md).
- **Origen:** `bytsscom_bytcore` (tablas `file_*`), antes en la especificación de M01.
- **Filas:** conteos de la copia local de SmartSIG, diciembre de 2026.
- **Orden:** se migra en la primera ola, junto con M01 (ADR-020 §3.3): quien subió cada versión se traduce con el `legacy_id` de `Person`, y las demás APIs traducen cada `id_fileheader` (carpeta) a sus documentos con `legacy_folder_id` de `Document`.
- **Modelo (ADR-028 §3.5):** `file_header` es una carpeta, `file_version` es un archivo y `file_link` muestra un archivo en otra carpeta sin copiarlo. En SMR, la carpeta la reemplaza el dueño del documento.

## 1. Inventario

| Origen | Filas | Decisión | Destino |
| :-- | --: | :-- | :-- |
| `file_header` | 1 948 184 | Unificar | Sin tabla: la carpeta pasa a ser el dueño de sus documentos (`DocumentOwner`) y su id queda en `documents.legacy_folder_id`. Las 976 946 carpetas vacías se descartan, salvo las 31 206 que solo tienen enlaces, que se migran como enlaces de su agregado destino |
| `file_version` | 1 652 675 | Transformar | `Document` y `DocumentVersion`: cada `file_version` sin `id_file_prev` es un `Document` con su primera versión; las 16 con `id_file_prev` son versiones siguientes de ese documento |
| `file_link` | 71 558 | Transformar | `DocumentLink` (§1.1) |
| `file_type` | 159 | Transformar | `DocumentType` |
| `file_type_access_role` | 20 | Transformar | Qué roles ven cada tipo de documento, según la equivalencia de roles |
| `tmp_file` | 51 152 | Descartar | Temporal |

Reglas (ADR-020 §3.5 y ADR-025 §3.8):

- Los binarios se copian una sola vez del EFS a S3 con AWS DataSync (copia completa antes del corte e incremental en el corte). Cada `DocumentVersion` guarda la clave `legacy/<ruta relativa>/<id_file>.<ext_fver>`, donde la ruta sale de `path` (o de la carpeta por defecto si está vacía), y queda `AVAILABLE` con su origen legado.
- `id_persona` → quién subió la versión (`Person`); `is_public` → visibilidad (`S` = `PUBLIC`, `N` = `PRIVATE`); `id_filetype` → tipo del documento; `id_fileheader` → `legacy_folder_id`; `id_file_prev` e `id_file_next` → `version_number` dentro del documento.
- Las versiones firmadas de SmartSIG solo se distinguen por el título « [F]». Se migran como versiones normales, con una marca de firmado en el legado, sin `SignatureRequest` (ADR-018).
- Cada módulo que referencia carpetas (`id_fileheader` en sus tablas) fija en su especificación de migración el dueño (`DocumentOwner`: API, agregado e id) de todos los documentos de esa carpeta, buscándolos por `legacy_folder_id`. Los documentos sin dueño en otro módulo quedan con dueño `platform-security` (M01), que decide su acceso como cualquier API dueña (ADR-028 §3.2).
- Los enlaces `/api/storage/view?idfile=` dentro de textos enriquecidos (bases, foro y respuestas a consultas) se reescriben al enlace estable de ADR-025 §3.7 en la especificación de M02.
- Conciliación adicional: archivos del EFS contra objetos en S3, versiones sin binario y una muestra de SHA-256.

- `file_type_access_role` → `document_type_access_roles`: cada rol de SmartSIG se traduce al grupo `smr-<role>` con la equivalencia de roles de M01 (§8 de [m01-platform-security.md](m01-platform-security.md)).
- La marca de firmado del legado (título « [F]») se guarda en `document_versions.legacy_signed`.

### 1.1 Enlaces (`file_link` → `DocumentLink`)

`file_link` (`id_fileheader`, `id_file`, `id_filetype`) muestra en una carpeta un archivo de otra, sin copiarlo. Se migra a `document_links`:

| Origen | Destino | Regla |
| :-- | :-- | :-- |
| `id_file` | `document_version_id` | La versión migrada con `legacy_id` = `id_file` |
| `id_fileheader` | `target_api`, `target_type`, `target_id` y `legacy_folder_id` | El agregado del módulo que referencia esa carpeta, según su especificación de migración |
| `id_filetype` | `display_document_type_id` | Solo si no es nulo (3 945 enlaces) |
| — | `created_by` | Usuario de sistema de la migración (SmartSIG no guarda quién enlazó) |

- Se descartan, y se cuentan en el informe de conciliación:
  - el enlace cuya carpeta destino no referencia ningún agregado migrado;
  - el enlace a la misma carpeta donde está el archivo (1 en la copia local).
- En SmartSIG ningún enlace apunta a una versión reemplazada (0 en la copia local) ni hay enlaces huérfanos o repetidos.

## 2. Por definir

1. **Plazo de conservación por tipo:** con PROCIENCIA (ADR-025 §3.9).

## 3. Validaciones

Además de las de ADR-020 §3.6:

- Toda `DocumentVersion` tiene su `Document`, y una muestra de binarios se abre desde SMR, también por un enlace histórico `idfile`.
- Por carpeta: los documentos con su `legacy_folder_id` = archivos de `file_version` con ese `id_fileheader`; los documentos de un agregado (propios más enlazados) = archivos que SmartSIG muestra en su carpeta (`file_version` más `file_link`).
- Enlaces migrados + descartados = filas de `file_link`.
- Archivos del EFS = objetos en S3 bajo `legacy/`; cero versiones sin binario; una muestra de SHA-256 coincide.
- Todo `Document` con dueño apunta a un agregado migrado en su módulo; los demás quedan con dueño `platform-security` o son `PUBLIC`.
