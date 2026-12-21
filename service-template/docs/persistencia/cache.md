---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: parcial
---

# Caché Redis

## Estado actual

El servicio **no cachea ningún dato**: [infrastructure/cache](../../service-template-infrastructure/src/main/java/com/smr/template/infrastructure/cache/package-info.java) solo contiene `package-info` y no hay `@Cacheable`/`@CacheEvict`. Redis aún no está incorporado en el entorno.

> **Pendiente:** Caché Redis para las lecturas del catálogo (`getCatalogItem`, `listCatalogItems`) cuando Redis esté disponible, con regiones, claves en inglés, `*CacheEntry` propio y evicción en `insert`/`update`/`updateStatus` (ADR-004). Lo define el equipo Backend tras confirmar Redis en el entorno.

## Infraestructura ya presente

| Elemento | Detalle | Fuente |
| :-- | :-- | :-- |
| `@EnableCaching` | Activo | [CacheConfig.java](../../service-template-bootstrap/src/main/java/com/smr/template/config/CacheConfig.java) |
| TTL | `spring.cache.redis.time-to-live: 10m`; `CacheConfig` lanza `IllegalStateException` al arrancar si falta | [application.yml](../../service-template-bootstrap/src/main/resources/application.yml) |
| Serialización | Claves `StringRedisSerializer`; valores JSON (`GenericJacksonJsonRedisSerializer`) con `PolymorphicTypeValidator` restringido a `com.smr.template.`, `java.util.`, `java.time.`, `java.math.`, `java.lang.` | `CacheConfig` |
| Nulos | `cache-null-values: false` -> se deshabilita el cacheo de nulos | `application.yml` |
| Degradación | `DegradedCacheErrorHandler`: ante fallo de Redis en get/put/evict/clear emite `log.warn` (operación, nombre de caché, tipo de error; sin claves ni valores) y continúa contra BD | `CacheConfig` |
| Pool Lettuce | `max-active: 16`, `max-idle: 8`, `min-idle: 0`, `max-wait: 500ms`; `timeout: 2s` | `application.yml` |
| Tipo de caché | `spring.cache.type: redis` | `application.yml` |

## Regiones y claves

No hay regiones definidas. Tabla a completar al implementar:

| Región | Clave | TTL | Evicción |
| :-- | :-- | :-- | :-- |
| _Pendiente_ | _Pendiente_ | 10m (global) | _Pendiente_ |

## Efecto operativo

La sonda `readiness` incluye `redis` ([observabilidad.md](../operacion/observabilidad.md)) y, mientras Redis no exista, la aplicación no arranca sin overrides de configuración. Ver [configuración](../operacion/configuracion.md).
