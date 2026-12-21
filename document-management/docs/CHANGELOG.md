---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: por definir
documentedCommit: sin-commits
updated: 2026-12-17
status: vigente
---

# Changelog — M11 `document-management`

Formato [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y [SemVer](https://semver.org/lang/es/). Un cambio incompatible de contrato se marca `### ⚠ Incompatible` e implica subir la versión mayor.

## [Unreleased]

### Added

- Solicitud al DBA registrada el 2026-12-16 (estado `Solicitada`): esquema `ssg_documents`: `document_types`, `document_type_access_roles`, `documents`, `document_versions`, `signature_requests`, `signature_tokens`, `idempotency_keys`, `outbox_events`, `inbox_events` y rol de aplicación de M11 (ADR-028, ADR-025, ADR-018). Ver `persistencia/solicitudes-dba.md`.
- Solicitud al DBA revisada el 2026-12-17, antes de entregarla (ADR-028 §3.5): nueva tabla `document_links` (enlace de una versión a otro agregado, antes `file_link`) con su índice por destino; en `documents`, `legacy_id` (único) pasa a `legacy_folder_id` (carpeta de SmartSIG, varios documentos por carpeta), con índice. Un documento es un archivo, no una carpeta.
