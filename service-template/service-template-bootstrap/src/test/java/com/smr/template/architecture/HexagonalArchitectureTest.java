package com.smr.template.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.smr.template.domain.exception.DomainException;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Verifica las fronteras de la arquitectura hexagonal definidas en {@code .claude/rules/}.
 * Cada regla valida un único comportamiento.
 */
@AnalyzeClasses(packages = "com.smr.template", importOptions = ImportOption.DoNotIncludeTests.class)
class HexagonalArchitectureTest {

    private static final String DOMAIN = "com.smr.template.domain..";
    private static final String APPLICATION = "com.smr.template.application..";
    private static final String INFRASTRUCTURE = "com.smr.template.infrastructure..";
    private static final String API = "com.smr.template.api..";

    @ArchTest
    static final ArchRule shouldKeepDomainFreeOfSpring = noClasses()
            .that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAPackage("org.springframework..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldKeepDomainFreeOfMyBatis = noClasses()
            .that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAPackage("org.apache.ibatis..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldKeepDomainFreeOfJackson = noClasses()
            .that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAnyPackage("com.fasterxml.jackson..", "tools.jackson..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldKeepDomainFreeOfJpa = noClasses()
            .that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAPackage("jakarta.persistence..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldKeepDomainFreeOfLombok = noClasses()
            .that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAPackage("lombok..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldKeepDomainFreeOfLogging = noClasses()
            .that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAPackage("org.slf4j..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldExtendDomainExceptionForEveryDomainExceptionClass = classes()
            .that().resideInAPackage("com.smr.template.domain.exception..")
            .and().doNotHaveSimpleName("package-info")
            .should().beAssignableTo(DomainException.class)
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldKeepDomainIndependentOfOuterLayers = noClasses()
            .that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAnyPackage(APPLICATION, INFRASTRUCTURE, API)
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldKeepApplicationIndependentOfAdapters = noClasses()
            .that().resideInAPackage(APPLICATION)
            .should().dependOnClassesThat().resideInAnyPackage(INFRASTRUCTURE, API)
            .allowEmptyShould(true);

    /** Cubre también Spring Cache, Spring Data Redis y Spring Web (transporte HTTP). */
    @ArchTest
    static final ArchRule shouldKeepApplicationFreeOfSpring = noClasses()
            .that().resideInAPackage(APPLICATION)
            .should().dependOnClassesThat().resideInAPackage("org.springframework..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldKeepApplicationFreeOfMyBatis = noClasses()
            .that().resideInAPackage(APPLICATION)
            .should().dependOnClassesThat().resideInAPackage("org.apache.ibatis..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldKeepApplicationFreeOfJdbc = noClasses()
            .that().resideInAPackage(APPLICATION)
            .should().dependOnClassesThat().resideInAnyPackage("java.sql..", "javax.sql..")
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldNotAccessInfrastructureFromApi = noClasses()
            .that().resideInAPackage(API)
            .should().dependOnClassesThat().resideInAPackage(INFRASTRUCTURE)
            .allowEmptyShould(true);

    @ArchTest
    static final ArchRule shouldNotAccessApiFromInfrastructure = noClasses()
            .that().resideInAPackage(INFRASTRUCTURE)
            .should().dependOnClassesThat().resideInAPackage(API)
            .allowEmptyShould(true);

    /** Ni el dominio ni la aplicación cifran: el cifrado de datos personales va en el adaptador (ADR-030 §3.9). */
    @ArchTest
    static final ArchRule shouldKeepCryptographyOutOfDomainAndApplication = noClasses()
            .that().resideInAnyPackage(DOMAIN, APPLICATION)
            .should().dependOnClassesThat().resideInAnyPackage("javax.crypto..", "java.security..")
            .allowEmptyShould(true);

    /** La auditoría la arma el adaptador del agregado, nunca un interceptor genérico de MyBatis (ADR-026). */
    @ArchTest
    static final ArchRule shouldNotUseMyBatisInterceptors = noClasses()
            .that().resideInAPackage("com.smr.template..")
            .should().implement("org.apache.ibatis.plugin.Interceptor")
            .allowEmptyShould(true);

    /** Ni el dominio ni la aplicación conocen el mensaje de auditoría ni el outbox (ADR-026). */
    @ArchTest
    static final ArchRule shouldKeepAuditMessageOutOfDomainAndApplication = noClasses()
            .that().resideInAnyPackage(DOMAIN, APPLICATION)
            .should().dependOnClassesThat().resideInAPackage("com.smr.template.infrastructure.audit..")
            .allowEmptyShould(true);

    /** Sin tipos AMQP en el dominio, la aplicación ni la capa REST: la mensajería es un adaptador (ADR-010). */
    @ArchTest
    static final ArchRule shouldKeepAmqpOutOfDomainApplicationAndApi = noClasses()
            .that().resideInAnyPackage(DOMAIN, APPLICATION, API)
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.amqp..", "com.rabbitmq..")
            .allowEmptyShould(true);

    /** El relay y {@code RabbitTemplate} viven solo en {@code *-infrastructure} (ADR-011 §4). */
    @ArchTest
    static final ArchRule shouldUseRabbitTemplateOnlyInInfrastructure = noClasses()
            .that().resideOutsideOfPackage(INFRASTRUCTURE)
            .should().dependOnClassesThat().haveFullyQualifiedName("org.springframework.amqp.rabbit.core.RabbitTemplate")
            .allowEmptyShould(true);

    /** El esquema lo administra el DBA: ninguna clase del servicio puede usar herramientas de migración. */
    @ArchTest
    static final ArchRule shouldNotUseSchemaMigrationTools = noClasses()
            .that().resideInAPackage("com.smr.template..")
            .should().dependOnClassesThat().resideInAnyPackage("org.flywaydb..", "liquibase..")
            .allowEmptyShould(true);
}
