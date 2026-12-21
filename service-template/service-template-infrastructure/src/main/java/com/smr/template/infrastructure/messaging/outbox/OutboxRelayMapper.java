package com.smr.template.infrastructure.messaging.outbox;

import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** Mapper MyBatis del relay. El SQL vive en {@code mapper/OutboxRelayMapper.xml}. */
@Mapper
public interface OutboxRelayMapper {

    /** Bloquea hasta {@code batchSize} registros {@code PENDING} vencidos; las otras instancias los saltan. */
    List<PendingOutboxEvent> lockPendingBatch(@Param("batchSize") int batchSize);

    int markPublished(@Param("eventId") String eventId, @Param("publishedAt") OffsetDateTime publishedAt);

    int reschedule(@Param("eventId") String eventId, @Param("attempts") int attempts,
            @Param("nextAttemptAt") OffsetDateTime nextAttemptAt, @Param("lastError") String lastError);

    int markFailed(@Param("eventId") String eventId, @Param("attempts") int attempts,
            @Param("lastError") String lastError);
}
