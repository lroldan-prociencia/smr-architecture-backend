package com.smr.template.infrastructure.messaging.outbox;

import java.time.OffsetDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * Mapper MyBatis del relay sobre {@code audit_outbox}. El SQL vive en {@code mapper/AuditOutboxRelayMapper.xml}. La
 * tabla no guarda exchange ni routing key: los recibe de {@code smr.audit}.
 */
@Mapper
public interface AuditOutboxRelayMapper {

    List<PendingOutboxEvent> lockPendingBatch(@Param("batchSize") int batchSize, @Param("exchange") String exchange,
            @Param("routingKey") String routingKey);

    int markPublished(@Param("eventId") String eventId, @Param("publishedAt") OffsetDateTime publishedAt);

    int reschedule(@Param("eventId") String eventId, @Param("attempts") int attempts,
            @Param("nextAttemptAt") OffsetDateTime nextAttemptAt, @Param("lastError") String lastError);

    int markDead(@Param("eventId") String eventId, @Param("attempts") int attempts,
            @Param("lastError") String lastError);
}
