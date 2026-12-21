---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: por definir
documentedCommit: sin-commits
updated: 2026-12-21
status: vigente
---

# Changelog — M0 `audit-monitoring`

Formato [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y [SemVer](https://semver.org/lang/es/). Un cambio incompatible de contrato se marca `### ⚠ Incompatible` e implica subir la versión mayor.

## [Unreleased]

### ⚠ Incompatible

- `audit-entry.v1` 1.1.0 (2026-12-21): se quita el bloque cifrado `protected`; `changes` y `sourceIp` pasan al cuerpo en claro, enmascarados en origen (los campos `*_enc` y los sensibles como `"changed"`). M0 ya no descifra. Ajuste de ADR-026 §3.4 por ADR-030 §5. Se mantiene `v1` porque ninguna API lo publica todavía.

### Added

- `audit-entry.v1` 1.2.0 (2026-12-21): tipo de entrada `SESSION`, solo de M01, con las acciones `SessionAction` (las nueve del DBA más las del segundo factor y el equipo confiable) y `details` de sesión; obligatorio, M0 no lo descarta y rechaza a la DLQ un `SESSION` de otra API. Sin renovaciones ni intentos con cuentas inexistentes. ADR-029 §3.7 ajustado por ADR-030 §5 (punto 3).
- Solicitud al DBA registrada el 2026-12-16 (estado `Solicitada`): esquema `ssg_audit`: `audit_entries` particionada por `occurred_at` (propuesta anual), `audit_policies` y rol de aplicación de M0, sin acceso para las demás APIs (ADR-026). Ver `persistencia/solicitudes-dba.md`.
- Contrato del mensaje `audit-entry.v1` (AsyncAPI 3.0, 2026-12-17) en `audit-monitoring-api/src/main/resources/asyncapi/audit-monitoring-audit-entries.yaml`: exchange `smr.<api>.audit`, cola `smr.audit-monitoring.audit-entries`, campos por tipo de entrada (`DATA_CHANGE`, `WRITE_REQUEST`) y bloque `protected` cifrado (RSA-OAEP-256 + A256GCM, AAD = `auditEntryId`). Alineado con el mensaje que produce `service-template` (ADR-026 §3.4).

### Changed

- `audit-entry.v1` (2026-12-21): `actorId` pasa a ser obligatorio y no nulo, porque el productor siempre lo llena; su descripción indica que el `sub` del usuario es el del token de M01 (ADR-029, aceptado). El contrato aún no tiene consumidores ni productores en uso, así que se mantiene `v1`.
