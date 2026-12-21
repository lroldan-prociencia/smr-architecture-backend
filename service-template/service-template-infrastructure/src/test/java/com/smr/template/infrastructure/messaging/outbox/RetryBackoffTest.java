package com.smr.template.infrastructure.messaging.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class RetryBackoffTest {

    private static final Duration INITIAL = Duration.ofSeconds(1);
    private static final Duration MAX = Duration.ofMinutes(10);

    @Test
    void shouldDoubleDelayOnEachAttempt() {
        assertThat(new RetryBackoff(INITIAL, MAX, fixed(Long.MAX_VALUE)).delayAfter(4))
                .isEqualTo(Duration.ofSeconds(8));
    }

    @Test
    void shouldNotExceedMaxBackoff() {
        assertThat(new RetryBackoff(INITIAL, MAX, fixed(Long.MAX_VALUE)).delayAfter(30)).isEqualTo(MAX);
    }

    @Test
    void shouldWaitAtLeastHalfOfDelayWithJitter() {
        assertThat(new RetryBackoff(INITIAL, MAX, fixed(0)).delayAfter(4)).isEqualTo(Duration.ofSeconds(4));
    }

    /** Devuelve {@code value} acotado al rango pedido. */
    private static RandomGenerator fixed(long value) {
        return new RandomGenerator() {
            @Override
            public long nextLong() {
                return value;
            }

            @Override
            public long nextLong(long bound) {
                return Math.min(value, bound - 1);
            }
        };
    }
}
