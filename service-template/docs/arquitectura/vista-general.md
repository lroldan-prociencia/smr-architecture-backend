---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: vigente
---

# Vista general (C4)

`service-template` es un microservicio Backend hexagonal (Java 25, Spring Boot 4.1, MyBatis, PostgreSQL, Spring Data Redis). Hoy expone un único recurso funcional: el CRUD de ítems de catálogo (`CatalogItem`) sobre la tabla heredada `lista`. Fuente de versiones: [pom.xml](../../pom.xml).

## Contexto (C4 nivel 1)

```mermaid
flowchart LR
    consumer["Consumidor REST<br/>(Frontend / otro servicio)"]
    idp["Servidor OAuth2/OIDC<br/>(emite JWT)"]
    svc["service-template<br/>API /v1/catalog-items"]
    db[("PostgreSQL<br/>tabla lista")]
    redis[("Redis<br/>sin uso funcional")]

    consumer -- "HTTPS + Bearer JWT" --> svc
    svc -- "valida JWT (issuer-uri)" --> idp
    svc -- "MyBatis (DML)" --> db
    svc -. "solo sonda readiness" .-> redis
```

- Frontera con consumidores: contrato [service-template-v1.yaml](../../service-template-api/src/main/resources/openapi/service-template-v1.yaml) (ver [endpoints](../api/endpoints.md)).
- La conexión a BD, Redis y el emisor OAuth2 se definen fuera del repositorio (ver [configuración](../operacion/configuracion.md)).

## Contenedores y capas (C4 nivel 2)

```mermaid
flowchart TB
    subgraph svc["service-template"]
        api["service-template-api<br/>CatalogItemController, GlobalExceptionHandler, CorrelationIdFilter"]
        app["service-template-application<br/>CatalogItemService"]
        dom["service-template-domain<br/>CatalogItem, puertos, excepciones"]
        infra["service-template-infrastructure<br/>CatalogItemPersistenceAdapter + MyBatis"]
        boot["service-template-bootstrap<br/>UseCaseConfig, SecurityConfig, CacheConfig"]
    end
    api --> app --> dom
    infra --> app
    boot --> api
    boot --> infra
```

Detalle de dependencias reales en [modulos.md](modulos.md).

## Relación con otros servicios

El servicio no invoca a otros microservicios: [infrastructure/client](../../service-template-infrastructure/src/main/java/com/smr/template/infrastructure/client/package-info.java) y [infrastructure/messaging](../../service-template-infrastructure/src/main/java/com/smr/template/infrastructure/messaging/package-info.java) solo contienen `package-info`. El [mapa de contextos](../../../.claude/rules/mapa-contextos.md) registra únicamente a `service-template` como `Vigente`.

> **Pendiente:** El Tech Lead debe completar el mapa de contextos (`.claude/rules/mapa-contextos.md`) con los contextos con los que se integrará este servicio; hasta entonces no hay integraciones que documentar.

## Decisiones aplicables

Resumen en [adr-resumen.md](../../../.claude/rules/adr-resumen.md): ADR-001 (hexagonal), ADR-002 (Virtual Threads, pools acotados), ADR-003 (MyBatis/DBA), ADR-005 (API First), ADR-007 (config externa). ADR-004 (caché) y ADR-008 (idempotencia/bloqueo optimista) están aceptados pero aún no implementados en este servicio (ver [cache.md](../persistencia/cache.md) y [casos-de-uso.md](../aplicacion/casos-de-uso.md)).
