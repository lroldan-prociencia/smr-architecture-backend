package com.smr.template.infrastructure.messaging.outbox;

import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * Tabla de salida que atiende el relay (ADR-011): {@code outbox_events} ({@link OutboxRelayMapper}) o
 * {@code audit_outbox} ({@link AuditOutboxRelaySource}). Estados del DBA (ADR-030 §5): {@code PENDING} sin enviar,
 * {@code FAILED} falló y se reintenta, {@code DEAD} agotó los intentos (alarma) y {@code PUBLISHED}. Todas las
 * operaciones corren en la transacción de {@link OutboxRelay#relayBatch()}.
 */
public interface OutboxRelaySource {

    /** Bloquea hasta {@code batchSize} registros {@code PENDING} o {@code FAILED} vencidos; las otras instancias los saltan. */
    List<PendingOutboxEvent> lockPendingBatch(@Param("batchSize") int batchSize);

    int markPublished(@Param("eventId") String eventId, @Param("publishedAt") OffsetDateTime publishedAt);

    /** Deja el registro en {@code FAILED} con el próximo intento. */
    int reschedule(@Param("eventId") String eventId, @Param("attempts") int attempts,
            @Param("nextAttemptAt") OffsetDateTime nextAttemptAt, @Param("lastError") String lastError);

    /** Deja el registro en {@code DEAD}: no se vuelve a intentar sin intervención. */
    int markDead(@Param("eventId") String eventId, @Param("attempts") int attempts,
            @Param("lastError") String lastError);
}
