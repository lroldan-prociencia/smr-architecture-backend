package com.smr.template.infrastructure.messaging.outbox;

import org.apache.ibatis.annotations.Mapper;

/** Mapper MyBatis del relay sobre {@code outbox_events}. El SQL vive en {@code mapper/OutboxRelayMapper.xml}. */
@Mapper
public interface OutboxRelayMapper extends OutboxRelaySource {
}
