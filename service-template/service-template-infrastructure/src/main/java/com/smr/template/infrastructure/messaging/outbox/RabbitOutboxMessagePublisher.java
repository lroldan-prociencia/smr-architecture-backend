package com.smr.template.infrastructure.messaging.outbox;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Publica el outbox en RabbitMQ con las propiedades de ADR-010 §3.4: entrega persistente, {@code message_id} =
 * {@code eventId}, {@code correlation_id}, {@code type} = routing key, {@code content_type} JSON y
 * {@code timestamp} = {@code occurredAt}; las demás cabeceras guardadas (traza) se copian tal cual.
 *
 * <p>{@code mandatory} en todo exchange salvo el de eventos ({@code smr.<api>.events}): en {@code .tasks} y
 * {@code .audit} un mensaje sin ruta es un error de configuración y cuenta como fallo (ADR-011 §3.3, ADR-026
 * §3.5.1). Requiere {@code spring.rabbitmq.publisher-confirm-type=correlated} y {@code publisher-returns=true}.
 */
@Component
public class RabbitOutboxMessagePublisher implements OutboxMessagePublisher {

    static final String EVENTS_EXCHANGE_SUFFIX = ".events";
    private static final String CORRELATION_ID_HEADER = "correlation_id";
    private static final TypeReference<Map<String, Object>> HEADERS_TYPE = new TypeReference<>() {
    };

    private final RabbitTemplate mandatoryTemplate;
    private final RabbitTemplate optionalTemplate;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Autowired
    public RabbitOutboxMessagePublisher(ConnectionFactory connectionFactory) {
        this(template(connectionFactory, true), template(connectionFactory, false));
    }

    RabbitOutboxMessagePublisher(RabbitTemplate mandatoryTemplate, RabbitTemplate optionalTemplate) {
        this.mandatoryTemplate = mandatoryTemplate;
        this.optionalTemplate = optionalTemplate;
    }

    @Override
    public List<PublishResult> publish(List<PendingOutboxEvent> events, Duration confirmTimeout) {
        List<Pending> sent = new ArrayList<>(events.size());
        for (PendingOutboxEvent event : events) {
            sent.add(send(event));
        }
        long deadline = System.nanoTime() + confirmTimeout.toNanos();
        List<PublishResult> results = new ArrayList<>(sent.size());
        for (Pending pending : sent) {
            results.add(pending.failure() != null ? pending.failure() : await(pending, deadline));
        }
        return results;
    }

    static boolean isMandatory(String exchange) {
        return !exchange.endsWith(EVENTS_EXCHANGE_SUFFIX);
    }

    private Pending send(PendingOutboxEvent event) {
        CorrelationData correlation = new CorrelationData(event.eventId());
        RabbitTemplate template = isMandatory(event.exchange()) ? mandatoryTemplate : optionalTemplate;
        try {
            template.send(event.exchange(), event.routingKey(), toMessage(event), correlation);
            return new Pending(event.eventId(), correlation, null);
        } catch (AmqpException e) {
            return new Pending(event.eventId(), correlation,
                    new PublishResult.Rejected(event.eventId(), "send failed: " + describe(e)));
        }
    }

    private static PublishResult await(Pending pending, long deadline) {
        long remaining = Math.max(0, deadline - System.nanoTime());
        try {
            CorrelationData.Confirm confirm = pending.correlation().getFuture().get(remaining, TimeUnit.NANOSECONDS);
            ReturnedMessage returned = pending.correlation().getReturned();
            if (returned != null) {
                return new PublishResult.Rejected(pending.eventId(),
                        "returned: " + returned.getReplyCode() + " " + returned.getReplyText());
            }
            return confirm.ack()
                    ? new PublishResult.Confirmed(pending.eventId())
                    : new PublishResult.Rejected(pending.eventId(), "nack: " + confirm.reason());
        } catch (TimeoutException e) {
            return new PublishResult.Rejected(pending.eventId(), "confirm timeout");
        } catch (ExecutionException e) {
            return new PublishResult.Rejected(pending.eventId(), "confirm failed: " + describe(e.getCause()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new PublishResult.Rejected(pending.eventId(), "interrupted");
        }
    }

    private Message toMessage(PendingOutboxEvent event) {
        MessageProperties properties = new MessageProperties();
        properties.setMessageId(event.eventId());
        properties.setType(event.routingKey());
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.setContentEncoding(StandardCharsets.UTF_8.name());
        properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        properties.setTimestamp(Date.from(event.occurredAt().toInstant()));
        if (event.headers() != null) {
            jsonMapper.readValue(event.headers(), HEADERS_TYPE).forEach((name, value) -> {
                if (CORRELATION_ID_HEADER.equals(name)) {
                    properties.setCorrelationId(String.valueOf(value));
                } else {
                    properties.setHeader(name, value);
                }
            });
        }
        return new Message(event.payload().getBytes(StandardCharsets.UTF_8), properties);
    }

    private static RabbitTemplate template(ConnectionFactory connectionFactory, boolean mandatory) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMandatory(mandatory);
        return template;
    }

    /** Solo el tipo y el mensaje técnico de la excepción: el cuerpo nunca entra en {@code last_error}. */
    private static String describe(Throwable error) {
        return error == null ? "unknown" : error.getClass().getSimpleName() + ": " + error.getMessage();
    }

    private record Pending(String eventId, CorrelationData correlation, PublishResult failure) {
    }
}
