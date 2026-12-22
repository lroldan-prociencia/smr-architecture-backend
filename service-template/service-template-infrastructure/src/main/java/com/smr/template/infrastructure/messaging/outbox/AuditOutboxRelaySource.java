package com.smr.template.infrastructure.messaging.outbox;

import com.smr.template.infrastructure.audit.AuditProperties;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * {@code audit_outbox} como tabla del relay (ADR-026 §3.5.1 y ADR-030): cada fila se publica en {@code smr.<api>.audit}
 * con la routing key {@code audit-entry.v1}, con la fila en JSON y sin sus columnas de control como cuerpo.
 */
@Component
public class AuditOutboxRelaySource implements OutboxRelaySource {

    private final AuditOutboxRelayMapper mapper;
    private final AuditProperties properties;

    public AuditOutboxRelaySource(AuditOutboxRelayMapper mapper, AuditProperties properties) {
        this.mapper = mapper;
        this.properties = properties;
    }

    @Override
    public List<PendingOutboxEvent> lockPendingBatch(int batchSize) {
        return mapper.lockPendingBatch(batchSize, properties.exchange(), properties.routingKey());
    }

    @Override
    public int markPublished(String eventId, OffsetDateTime publishedAt) {
        return mapper.markPublished(eventId, publishedAt);
    }

    @Override
    public int reschedule(String eventId, int attempts, OffsetDateTime nextAttemptAt, String lastError) {
        return mapper.reschedule(eventId, attempts, nextAttemptAt, lastError);
    }

    @Override
    public int markDead(String eventId, int attempts, String lastError) {
        return mapper.markDead(eventId, attempts, lastError);
    }
}
