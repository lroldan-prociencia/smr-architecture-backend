package com.smr.template.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.smr.template.infrastructure.audit.AuditProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Enlaza {@code smr.audit} desde el {@code application.yml} real de la plantilla (ADR-026). */
class AuditPropertiesBindingTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(AuditConfig.class);

    @Test
    void shouldKeepAggregateTypeCaseInCatalog() {
        contextRunner.run(context -> assertThat(context.getBean(AuditProperties.class).aggregates())
                .containsKey("CatalogItem"));
    }

    @Test
    void shouldDeriveAuditExchangeFromApplicationName() {
        contextRunner.run(context -> assertThat(context.getBean(AuditProperties.class).exchange())
                .isEqualTo("smr.service-template.audit"));
    }

    @Test
    void shouldBindSourceApiCode() {
        contextRunner.run(context -> assertThat(context.getBean(AuditProperties.class).sourceApi()).isEqualTo("M01"));
    }

    @Test
    void shouldFailToStartWithInvalidSourceApiCode() {
        contextRunner.withPropertyValues("smr.audit.source-api=M12")
                .run(context -> assertThat(context).hasFailed());
    }
}
