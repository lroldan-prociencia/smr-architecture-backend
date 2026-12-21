---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: por definir
documentedCommit: sin-commits
updated: 2026-12-17
status: vigente
---

# Changelog — M01 `platform-security`

Formato [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y [SemVer](https://semver.org/lang/es/). Un cambio incompatible de contrato se marca `### ⚠ Incompatible` e implica subir la versión mayor.

## [Unreleased]

### Added

- Solicitud al DBA registrada el 2026-12-17 (estado `Solicitada`): esquema `ssg_security`. Script 1: `persons`, `person_contacts`, `person_identity_documents`, `institutions`, `bank_account_details`, `catalog_types`, `catalog_items`, `message_templates`, `notifications`, `organizational_units`, `idempotency_keys`, `outbox_events`, `inbox_events` y rol de aplicación de M01 (ADR-017). Script 2, condicionado a que se acepte ADR-029: `users`, `roles`, `user_roles`, `menu_items`, `role_menu_items`, `user_sessions`, `session_refresh_tokens`, `trusted_devices`, `login_challenges` y `password_reset_tokens`. Ver `persistencia/solicitudes-dba.md`.
