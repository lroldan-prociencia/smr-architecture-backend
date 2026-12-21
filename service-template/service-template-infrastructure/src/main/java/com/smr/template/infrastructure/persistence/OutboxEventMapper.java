package com.smr.template.infrastructure.persistence;

import org.apache.ibatis.annotations.Mapper;

/** Mapper MyBatis de {@code outbox_events}. El SQL vive en {@code mapper/OutboxEventMapper.xml}. */
@Mapper
public interface OutboxEventMapper {

    int insert(OutboxEventRow row);
}
