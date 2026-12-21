package com.smr.template.infrastructure.messaging.outbox;

import java.time.Duration;
import java.util.List;

/** Publica un lote del outbox en el broker y espera sus confirmaciones. */
public interface OutboxMessagePublisher {

    /**
     * @param events lote ordenado por {@code occurredAt}
     * @param confirmTimeout espera máxima de las confirmaciones de todo el lote
     * @return un resultado por registro, en el mismo orden
     */
    List<PublishResult> publish(List<PendingOutboxEvent> events, Duration confirmTimeout);
}
