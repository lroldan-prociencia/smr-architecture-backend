package com.smr.template.infrastructure.messaging.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class OutboxRelayTest {

    private static final Instant NOW = Instant.parse("2026-12-16T15:00:00Z");
    private static final String EVENT_ID = "0193f0a0-0000-7000-8000-000000000001";

    private final OutboxRelayMapper mapper = mock(OutboxRelayMapper.class);
    private final OutboxMessagePublisher publisher = mock(OutboxMessagePublisher.class);
    private final OutboxRelayProperties properties = new OutboxRelayProperties(true, Duration.ofSeconds(1), 100,
            Duration.ofSeconds(5), 3, Duration.ofSeconds(1), Duration.ofMinutes(10));
    /** Jitter fijo en el máximo: la espera es exactamente initial × 2^(intento-1). */
    private final RandomGenerator maxJitter = new RandomGenerator() {
        @Override
        public long nextLong() {
            return 0;
        }

        @Override
        public long nextLong(long bound) {
            return bound - 1;
        }
    };
    private final OutboxRelay relay = new OutboxRelay(mapper, publisher, properties, maxJitter,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void shouldMarkPublishedWhenBrokerConfirms() {
        givenPending(event(0), new PublishResult.Confirmed(EVENT_ID));

        relay.relayBatch();

        verify(mapper).markPublished(EVENT_ID, OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
    }

    @Test
    void shouldAddOneAttemptWhenBrokerRejects() {
        givenPending(event(0), new PublishResult.Rejected(EVENT_ID, "nack: x"));

        relay.relayBatch();

        verify(mapper).reschedule(eq(EVENT_ID), eq(1), any(), eq("nack: x"));
    }

    @Test
    void shouldScheduleNextAttemptWithExponentialBackoff() {
        givenPending(event(1), new PublishResult.Rejected(EVENT_ID, "nack: x"));

        relay.relayBatch();

        verify(mapper).reschedule(EVENT_ID, 2, OffsetDateTime.ofInstant(NOW.plusSeconds(2), ZoneOffset.UTC), "nack: x");
    }

    @Test
    void shouldMoveToFailedWhenAttemptsAreExhausted() {
        givenPending(event(2), new PublishResult.Rejected(EVENT_ID, "returned: 312 NO_ROUTE"));

        relay.relayBatch();

        verify(mapper).markFailed(EVENT_ID, 3, "returned: 312 NO_ROUTE");
    }

    @Test
    void shouldNotRescheduleWhenAttemptsAreExhausted() {
        givenPending(event(2), new PublishResult.Rejected(EVENT_ID, "nack: x"));

        relay.relayBatch();

        verify(mapper, never()).reschedule(anyString(), anyInt(), any(), anyString());
    }

    @Test
    void shouldTruncateLastErrorToColumnLength() {
        givenPending(event(0), new PublishResult.Rejected(EVENT_ID, "x".repeat(1500)));

        relay.relayBatch();

        verify(mapper).reschedule(eq(EVENT_ID), eq(1), any(), eq("x".repeat(OutboxRelay.LAST_ERROR_MAX_LENGTH)));
    }

    @Test
    void shouldNotCallBrokerWhenNothingIsPending() {
        when(mapper.lockPendingBatch(100)).thenReturn(List.of());

        relay.relayBatch();

        verifyNoInteractions(publisher);
    }

    @Test
    void shouldReturnNumberOfProcessedEvents() {
        givenPending(event(0), new PublishResult.Confirmed(EVENT_ID));

        assertThat(relay.relayBatch()).isEqualTo(1);
    }

    private void givenPending(PendingOutboxEvent event, PublishResult result) {
        when(mapper.lockPendingBatch(100)).thenReturn(List.of(event));
        when(publisher.publish(List.of(event), properties.confirmTimeout())).thenReturn(List.of(result));
    }

    private static PendingOutboxEvent event(int attempts) {
        return new PendingOutboxEvent(EVENT_ID, "smr.service-template.audit", "audit-entry.v1", "{}", null, attempts,
                OffsetDateTime.ofInstant(NOW.minusSeconds(10), ZoneOffset.UTC));
    }
}
