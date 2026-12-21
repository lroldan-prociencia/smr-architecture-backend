package com.smr.template.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.smr.template.infrastructure.messaging.outbox.OutboxRelayProperties;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Enlaza {@code smr.outbox.relay} y la configuración de RabbitMQ desde el {@code application.yml} real (ADR-011). */
class OutboxRelayPropertiesBindingTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(RelayPropertiesOnly.class);

    @Test
    void shouldBindBatchSizeFromApplicationYaml() {
        contextRunner.run(context -> assertThat(context.getBean(OutboxRelayProperties.class).batchSize())
                .isEqualTo(100));
    }

    @Test
    void shouldBindConfirmTimeoutFromApplicationYaml() {
        contextRunner.run(context -> assertThat(context.getBean(OutboxRelayProperties.class).confirmTimeout())
                .isEqualTo(Duration.ofSeconds(5)));
    }

    @Test
    void shouldRequireCorrelatedPublisherConfirms() {
        contextRunner.run(context -> assertThat(context.getEnvironment()
                .getProperty("spring.rabbitmq.publisher-confirm-type")).isEqualTo("correlated"));
    }

    @Test
    void shouldRequirePublisherReturnsForMandatoryMessages() {
        contextRunner.run(context -> assertThat(context.getEnvironment()
                .getProperty("spring.rabbitmq.publisher-returns")).isEqualTo("true"));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(OutboxRelayProperties.class)
    static class RelayPropertiesOnly {
    }
}
