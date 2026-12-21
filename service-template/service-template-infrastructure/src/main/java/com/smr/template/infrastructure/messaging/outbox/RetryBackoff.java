package com.smr.template.infrastructure.messaging.outbox;

import java.time.Duration;
import java.util.random.RandomGenerator;

/**
 * Espera exponencial con jitter entre reintentos (ADR-011 §3.3): {@code initial × 2^(intento-1)}, con tope, y un
 * valor al azar entre la mitad y el total, para que las instancias no reintenten a la vez.
 */
final class RetryBackoff {

    private final Duration initial;
    private final Duration max;
    private final RandomGenerator random;

    RetryBackoff(Duration initial, Duration max, RandomGenerator random) {
        this.initial = initial;
        this.max = max;
        this.random = random;
    }

    /** @param attempt intento que acaba de fallar, desde 1 */
    Duration delayAfter(int attempt) {
        long cap = max.toMillis();
        long exponential = initial.toMillis() << Math.min(attempt - 1, 30);
        long ceiling = exponential <= 0 || exponential > cap ? cap : exponential;
        long half = ceiling / 2;
        return Duration.ofMillis(half + random.nextLong(ceiling - half + 1));
    }
}
