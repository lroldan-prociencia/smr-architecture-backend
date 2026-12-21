---
serviceVersion: 0.0.1-SNAPSHOT
apiVersion: 1.0.0
documentedCommit: sin-commits
updated: 2026-12-08
status: vigente
---

# Módulos y reglas ArchUnit

Módulos declarados en el [pom padre](../../pom.xml) (`com.smr:service-template:0.0.1-SNAPSHOT`, padre `spring-boot-starter-parent:4.1.3`, `java.version` 25).

## Dependencias reales entre módulos

| Módulo | Depende de (internos) | Dependencias externas relevantes | POM |
| :-- | :-- | :-- | :-- |
| `service-template-domain` | — | solo `junit-jupiter` y `assertj-core` en `test` | [pom](../../service-template-domain/pom.xml) |
| `service-template-application` | domain | `slf4j-api`, `lombok`; test: JUnit, AssertJ, Mockito | [pom](../../service-template-application/pom.xml) |
| `service-template-infrastructure` | application (domain transitivo) | `mybatis-spring-boot-starter`, `postgresql` (runtime), `spring-boot-starter-data-redis`, `spring-boot-starter-cache`, `commons-pool2`, `resilience4j-spring-boot4`, `lombok` | [pom](../../service-template-infrastructure/pom.xml) |
| `service-template-api` | application | `spring-boot-starter-webmvc`, `-validation`, `-security-oauth2-resource-server`, `springdoc-openapi-starter-webmvc-ui`, `jakarta.annotation-api`, `lombok`, plugin `openapi-generator-maven-plugin` | [pom](../../service-template-api/pom.xml) |
| `service-template-bootstrap` | api, infrastructure | `spring-boot-starter-actuator`, `spring-boot-starter-opentelemetry`, `lombok`, `spring-boot-maven-plugin`; test: `archunit-junit5` | [pom](../../service-template-bootstrap/pom.xml) |
| `service-template-contract-tests` | bootstrap (test) | `spring-boot-starter-webmvc-test`, `spring-security-test` | [pom](../../service-template-contract-tests/pom.xml) |

```mermaid
flowchart LR
    boot[bootstrap] --> api
    boot --> infra[infrastructure]
    api --> app[application]
    infra --> app
    app --> dom[domain]
    ct[contract-tests] -. test .-> boot
```

Notas:

- `infrastructure` no depende de `api` ni viceversa; solo `bootstrap` los ensambla.
- El punto de entrada [ServiceTemplateApplication.java](../../service-template-bootstrap/src/main/java/com/smr/template/ServiceTemplateApplication.java) usa `@MapperScan` sobre `com.smr.template.infrastructure.persistence`.

## Reglas ArchUnit

Fuente: [HexagonalArchitectureTest.java](../../service-template-bootstrap/src/test/java/com/smr/template/architecture/HexagonalArchitectureTest.java) (analiza `com.smr.template` sin clases de test; todas con `allowEmptyShould(true)`).

| Regla (`@ArchTest`) | Verifica |
| :-- | :-- |
| `shouldKeepDomainFreeOfSpring` | domain sin `org.springframework..` |
| `shouldKeepDomainFreeOfMyBatis` | domain sin `org.apache.ibatis..` |
| `shouldKeepDomainFreeOfJackson` | domain sin `com.fasterxml.jackson..` / `tools.jackson..` |
| `shouldKeepDomainFreeOfJpa` | domain sin `jakarta.persistence..` |
| `shouldKeepDomainFreeOfLombok` | domain sin `lombok..` |
| `shouldKeepDomainFreeOfLogging` | domain sin `org.slf4j..` |
| `shouldExtendDomainExceptionForEveryDomainExceptionClass` | toda clase de `domain.exception` es `DomainException` |
| `shouldKeepDomainIndependentOfOuterLayers` | domain no depende de application/infrastructure/api |
| `shouldKeepApplicationIndependentOfAdapters` | application no depende de infrastructure/api |
| `shouldKeepApplicationFreeOfSpring` | application sin `org.springframework..` |
| `shouldKeepApplicationFreeOfMyBatis` | application sin `org.apache.ibatis..` |
| `shouldKeepApplicationFreeOfJdbc` | application sin `java.sql..` / `javax.sql..` |
| `shouldNotAccessInfrastructureFromApi` | api no depende de infrastructure |
| `shouldNotAccessApiFromInfrastructure` | infrastructure no depende de api |
| `shouldNotUseSchemaMigrationTools` | ninguna clase usa librerías de migración de esquema (el esquema es del DBA) |

Reglas de referencia: [bootstrap-archunit.md](../../../.claude/rules/bootstrap-archunit.md), [dominio-aplicacion.md](../../../.claude/rules/dominio-aplicacion.md).

> **Pendiente:** No hay regla ArchUnit que impida `@Cacheable`/`@CacheEvict` fuera de `infrastructure`, ni `@Transactional` en `application`, ni SQL en anotaciones de mappers (ver hallazgos en la entrega de documentación). Lo define el Tech Lead / `@auditor-archunit`.
