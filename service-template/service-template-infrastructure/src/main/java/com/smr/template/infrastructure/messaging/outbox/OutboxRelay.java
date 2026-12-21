package com.smr.template.infrastructure.messaging.outbox;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.random.RandomGenerator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Un ciclo del relay (ADR-011 §3.3), en una transacción local: bloquea un lote, lo publica, espera las
 * confirmaciones y actualiza cada registro. Si la instancia cae antes del commit, los registros vuelven a
 * {@code PENDING} y se publican de nuevo (entrega al menos una vez; el consumidor descarta el duplicado).
 */
@Slf4j
@Component
public class OutboxRelay {

    static final int LAST_ERROR_MAX_LENGTH = 1000;

    private final OutboxRelayMapper mapper;
    private final OutboxMessagePublisher publisher;
    private final OutboxRelayProperties properties;
    private final RetryBackoff backoff;
    private final Clock clock;

    @Autowired
    public OutboxRelay(OutboxRelayMapper mapper, OutboxMessagePublisher publisher, OutboxRelayProperties properties) {
        this(mapper, publisher, properties, RandomGenerator.getDefault(), Clock.systemUTC());
    }

    OutboxRelay(OutboxRelayMapper mapper, OutboxMessagePublisher publisher, OutboxRelayProperties properties,
            RandomGenerator random, Clock clock) {
        this.mapper = mapper;
        this.publisher = publisher;
        this.properties = properties;
        this.backoff = new RetryBackoff(properties.initialBackoff(), properties.maxBackoff(), random);
        this.clock = clock;
    }

    /** @return registros procesados; si es igual al tamaño de lote, conviene otro ciclo sin esperar */
    @Transactional
    public int relayBatch() {
        List<PendingOutboxEvent> batch = mapper.lockPendingBatch(properties.batchSize());
        if (batch.isEmpty()) {
            return 0;
        }
        List<PublishResult> results = publisher.publish(batch, properties.confirmTimeout());
        for (int i = 0; i < batch.size(); i++) {
            apply(batch.get(i), results.get(i));
        }
        return batch.size();
    }

    private void apply(PendingOutboxEvent event, PublishResult result) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        switch (result) {
            case PublishResult.Confirmed confirmed -> mapper.markPublished(confirmed.eventId(), now);
            case PublishResult.Rejected rejected -> {
                int attempts = event.attempts() + 1;
                String lastError = truncate(rejected.reason());
                if (attempts >= properties.maxAttempts()) {
                    mapper.markFailed(event.eventId(), attempts, lastError);
                    log.error("Outbox event moved to FAILED eventId={} exchange={} attempts={} reason={}",
                            event.eventId(), event.exchange(), attempts, lastError);
                } else {
                    mapper.reschedule(event.eventId(), attempts, now.plus(backoff.delayAfter(attempts)), lastError);
                    log.warn("Outbox event rescheduled eventId={} exchange={} attempts={} reason={}",
                            event.eventId(), event.exchange(), attempts, lastError);
                }
            }
        }
    }

    private static String truncate(String reason) {
        return reason.length() <= LAST_ERROR_MAX_LENGTH ? reason : reason.substring(0, LAST_ERROR_MAX_LENGTH);
    }
}
