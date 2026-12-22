package com.smr.template.config;

import com.smr.template.infrastructure.audit.AuditProperties;
import com.smr.template.infrastructure.messaging.outbox.AuditOutboxRelaySource;
import com.smr.template.infrastructure.messaging.outbox.OutboxMessagePublisher;
import com.smr.template.infrastructure.messaging.outbox.OutboxRelay;
import com.smr.template.infrastructure.messaging.outbox.OutboxRelayMapper;
import com.smr.template.infrastructure.messaging.outbox.OutboxRelayProperties;
import java.util.List;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Mensajería con RabbitMQ (ADR-010 y ADR-011).
 *
 * <ul>
 *   <li><b>Topología:</b> el productor declara solo sus exchanges. Hoy la plantilla tiene únicamente el de auditoría,
 *       {@code smr.<api>.audit} ({@code direct}, durable; ADR-026 §3.5.1). La cola
 *       {@code smr.audit-monitoring.audit-entries} y su enlace los declara M0, no esta API. Una API con eventos o
 *       tareas agrega aquí {@code smr.<api>.events} y {@code smr.<api>.tasks} ({@code topic}).</li>
 *   <li><b>Relay:</b> uno por tabla de salida, {@code outbox_events} (eventos y tareas) y {@code audit_outbox}
 *       (auditoría, ADR-030); corren en todas las instancias y {@code smr.outbox.relay.enabled=false} los apaga en
 *       una.</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(OutboxRelayProperties.class)
public class MessagingConfig {

    @Bean
    Declarables auditExchange(AuditProperties auditProperties) {
        DirectExchange exchange = ExchangeBuilder.directExchange(auditProperties.exchange()).durable(true).build();
        return new Declarables(exchange);
    }

    @Bean
    OutboxRelay eventOutboxRelay(OutboxRelayMapper mapper, OutboxMessagePublisher publisher,
            OutboxRelayProperties properties) {
        return new OutboxRelay(mapper, publisher, properties);
    }

    @Bean
    OutboxRelay auditOutboxRelay(AuditOutboxRelaySource source, OutboxMessagePublisher publisher,
            OutboxRelayProperties properties) {
        return new OutboxRelay(source, publisher, properties);
    }

    @Bean
    @ConditionalOnBooleanProperty(name = "smr.outbox.relay.enabled", matchIfMissing = true)
    OutboxRelayScheduler outboxRelayScheduler(List<OutboxRelay> relays, OutboxRelayProperties properties) {
        return new OutboxRelayScheduler(relays, properties);
    }
}
