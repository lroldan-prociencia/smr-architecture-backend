---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: vigente
---

# Documentación de arquitectura: service-template

Documentación derivada del código, versionada junto a él (Git es la fuente de versiones; no hay copias por versión). Versión documentada: servicio `0.0.1-SNAPSHOT`, API `1.0.0`, commit `sin-commits` (el repositorio aún no tiene commits). Guía general del servicio: [README del servicio](../README.md).

| Documento | Contenido | Estado |
| :-- | :-- | :-- |
| [CHANGELOG.md](CHANGELOG.md) | Historial de cambios (Keep a Changelog + SemVer) | vigente |
| [arquitectura/vista-general.md](arquitectura/vista-general.md) | Contexto C4 y relación con otros servicios | vigente |
| [arquitectura/modulos.md](arquitectura/modulos.md) | Módulos, dependencias y reglas ArchUnit | vigente |
| [dominio/modelo.md](dominio/modelo.md) | Agregado `CatalogItem`, VOs y excepciones -> HTTP | vigente |
| [dominio/puertos.md](dominio/puertos.md) | Puerto `CatalogItemRepository` y su adaptador | vigente |
| [aplicacion/casos-de-uso.md](aplicacion/casos-de-uso.md) | Comandos, consultas, servicio, transacciones | vigente |
| [api/endpoints.md](api/endpoints.md) | Endpoints por `operationId` | vigente |
| [api/errores.md](api/errores.md) | Catálogo `ProblemDetail` | vigente |
| [persistencia/mappers.md](persistencia/mappers.md) | Statements MyBatis sobre la tabla `lista` | vigente |
| [persistencia/cache.md](persistencia/cache.md) | Caché Redis (sin uso funcional aún) | parcial |
| [persistencia/solicitudes-dba.md](persistencia/solicitudes-dba.md) | Registro de solicitudes al DBA | vigente |
| [operacion/configuracion.md](operacion/configuracion.md) | Perfiles y claves de configuración (solo nombres) | vigente |
| [operacion/observabilidad.md](operacion/observabilidad.md) | Correlación, logs, sondas, seguridad, resiliencia | parcial |

## Fuentes de verdad (no duplicadas aquí)

- Contrato REST: [service-template-v1.yaml](../service-template-api/src/main/resources/openapi/service-template-v1.yaml)
- Reglas: [.claude/rules/](../../.claude/rules/); ADRs: [adr-resumen.md](../../.claude/rules/adr-resumen.md)

## Pendientes abiertos

Resumen (detalle en cada documento):

1. Resincronizar la secuencia `lista_idlista_seq` y agregar `lista.version` (DBA) -> [solicitudes-dba.md](persistencia/solicitudes-dba.md).
2. `Idempotency-Key` en `POST` (ADR del almacén pendiente) -> [casos-de-uso.md](aplicacion/casos-de-uso.md).
3. Caché Redis y estado de la sonda `readiness`/arranque sin Redis -> [cache.md](persistencia/cache.md), [configuracion.md](operacion/configuracion.md).
4. Scopes `catalog-items:read/write` en el servidor de autorización -> [endpoints.md](api/endpoints.md).
5. Conexión local por defecto (`localhost:5434`) definida fuera del repo -> [configuracion.md](operacion/configuracion.md).
6. Mapa de contextos sin completar; OpenTelemetry y resiliencia sin configurar -> [vista-general.md](arquitectura/vista-general.md), [observabilidad.md](operacion/observabilidad.md).
