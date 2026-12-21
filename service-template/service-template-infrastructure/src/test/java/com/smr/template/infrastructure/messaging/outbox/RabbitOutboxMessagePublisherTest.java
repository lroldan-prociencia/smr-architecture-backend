package com.smr.template.infrastructure.messaging.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class RabbitOutboxMessagePublisherTest {

    private static final String EVENT_ID = "0193f0a0-0000-7000-8000-000000000001";
    private static final String AUDIT_EXCHANGE = "smr.service-template.audit";
    private static final String EVENTS_EXCHANGE = "smr.service-template.events";
    private static final Duration TIMEOUT = Duration.ofMillis(200);

    private final RabbitTemplate mandatoryTemplate = mock(RabbitTemplate.class);
    private final RabbitTemplate optionalTemplate = mock(RabbitTemplate.class);
    private final RabbitOutboxMessagePublisher publisher =
            new RabbitOutboxMessagePublisher(mandatoryTemplate, optionalTemplate);

    @Test
    void shouldConfirmWhenBrokerAcks() {
        onSend(mandatoryTemplate, (message, correlation) -> correlation.getFuture()
                .complete(new CorrelationData.Confirm(true, null)));

        assertThat(publish(AUDIT_EXCHANGE, null)).isEqualTo(new PublishResult.Confirmed(EVENT_ID));
    }

    @Test
    void shouldRejectWhenBrokerNacks() {
        onSend(mandatoryTemplate, (message, correlation) -> correlation.getFuture()
                .complete(new CorrelationData.Confirm(false, "queue full")));

        assertThat(publish(AUDIT_EXCHANGE, null)).isEqualTo(new PublishResult.Rejected(EVENT_ID, "nack: queue full"));
    }

    @Test
    void shouldRejectMandatoryMessageReturnedWithoutRoute() {
        onSend(mandatoryTemplate, (message, correlation) -> {
            correlation.setReturned(new ReturnedMessage(message, 312, "NO_ROUTE", AUDIT_EXCHANGE, "audit-entry.v1"));
            correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
        });

        assertThat(publish(AUDIT_EXCHANGE, null))
                .isEqualTo(new PublishResult.Rejected(EVENT_ID, "returned: 312 NO_ROUTE"));
    }

    @Test
    void shouldRejectWhenConfirmDoesNotArriveInTime() {
        onSend(mandatoryTemplate, (message, correlation) -> {
        });

        assertThat(publish(AUDIT_EXCHANGE, null)).isEqualTo(new PublishResult.Rejected(EVENT_ID, "confirm timeout"));
    }

    @Test
    void shouldRejectWhenBrokerIsUnreachable() {
        doThrow(new AmqpConnectException(new java.net.ConnectException("refused"))).when(mandatoryTemplate)
                .send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));

        assertThat(publish(AUDIT_EXCHANGE, null)).isInstanceOf(PublishResult.Rejected.class);
    }

    @Test
    void shouldPublishAuditMessagesAsMandatory() {
        onSend(mandatoryTemplate, ack());

        publish(AUDIT_EXCHANGE, null);

        verify(optionalTemplate, never()).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    }

    @Test
    void shouldPublishIntegrationEventsWithoutMandatory() {
        onSend(optionalTemplate, ack());

        publish(EVENTS_EXCHANGE, null);

        verify(mandatoryTemplate, never()).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    }

    @Test
    void shouldUseEventIdAsMessageId() {
        assertThat(sentProperties(null).getMessageId()).isEqualTo(EVENT_ID);
    }

    @Test
    void shouldUseRoutingKeyAsMessageType() {
        assertThat(sentProperties(null).getType()).isEqualTo("audit-entry.v1");
    }

    @Test
    void shouldPublishPersistentMessages() {
        assertThat(sentProperties(null).getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
    }

    @Test
    void shouldPublishJsonContentType() {
        assertThat(sentProperties(null).getContentType()).isEqualTo(MessageProperties.CONTENT_TYPE_JSON);
    }

    @Test
    void shouldTakeCorrelationIdFromStoredHeaders() {
        assertThat(sentProperties("{\"correlation_id\":\"c-123\"}").getCorrelationId()).isEqualTo("c-123");
    }

    @Test
    void shouldCopyOtherStoredHeaders() {
        assertThat(sentProperties("{\"traceparent\":\"00-abc-def-01\"}").<String>getHeader("traceparent"))
                .isEqualTo("00-abc-def-01");
    }

    private MessageProperties sentProperties(String headers) {
        onSend(mandatoryTemplate, ack());
        publish(AUDIT_EXCHANGE, headers);
        ArgumentCaptor<Message> message = ArgumentCaptor.forClass(Message.class);
        verify(mandatoryTemplate).send(eq(AUDIT_EXCHANGE), eq("audit-entry.v1"), message.capture(),
                any(CorrelationData.class));
        return message.getValue().getMessageProperties();
    }

    private PublishResult publish(String exchange, String headers) {
        PendingOutboxEvent event = new PendingOutboxEvent(EVENT_ID, exchange, "audit-entry.v1", "{\"a\":1}", headers,
                0, OffsetDateTime.of(2026, 12, 16, 15, 0, 0, 0, ZoneOffset.UTC));
        return publisher.publish(List.of(event), TIMEOUT).getFirst();
    }

    private static BiConsumer<Message, CorrelationData> ack() {
        return (message, correlation) -> correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
    }

    private static void onSend(RabbitTemplate template, BiConsumer<Message, CorrelationData> broker) {
        doAnswer(invocation -> {
            broker.accept(invocation.getArgument(2), invocation.getArgument(3));
            return null;
        }).when(template).send(anyString(), anyString(), any(Message.class), any(CorrelationData.class));
    }
}
