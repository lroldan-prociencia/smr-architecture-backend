package com.smr.template.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smr.template.infrastructure.messaging.outbox.OutboxRelay;
import com.smr.template.infrastructure.messaging.outbox.OutboxRelayProperties;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class OutboxRelaySchedulerTest {

    private final OutboxRelay relay = mock(OutboxRelay.class);
    private final OutboxRelay otherRelay = mock(OutboxRelay.class);
    private final OutboxRelayProperties properties = new OutboxRelayProperties(true, Duration.ofHours(1), 2,
            Duration.ofSeconds(1), 10, Duration.ofSeconds(1), Duration.ofMinutes(10));
    private final OutboxRelayScheduler scheduler = new OutboxRelayScheduler(List.of(relay, otherRelay), properties);

    @AfterEach
    void stopScheduler() {
        if (scheduler.isRunning()) {
            scheduler.stop();
        }
    }

    @Test
    void shouldRunAnotherBatchWithoutWaitingWhileBatchesAreFull() {
        when(relay.relayBatch()).thenReturn(2, 2, 1);
        scheduler.start();

        scheduler.drain();

        verify(relay, times(3)).relayBatch();
    }

    @Test
    void shouldKeepSchedulerAliveWhenCycleFails() {
        when(relay.relayBatch()).thenThrow(new IllegalStateException("database down"));
        scheduler.start();

        assertThatCode(scheduler::drain).doesNotThrowAnyException();
    }

    @Test
    void shouldRunOtherRelaysWhenOneFails() {
        when(relay.relayBatch()).thenThrow(new IllegalStateException("database down"));
        scheduler.start();

        scheduler.drain();

        verify(otherRelay).relayBatch();
    }

    @Test
    void shouldNotTakeNewBatchesAfterStop() {
        when(relay.relayBatch()).thenReturn(2);
        scheduler.start();
        scheduler.stop();

        scheduler.drain();

        verify(relay, times(0)).relayBatch();
    }
}
