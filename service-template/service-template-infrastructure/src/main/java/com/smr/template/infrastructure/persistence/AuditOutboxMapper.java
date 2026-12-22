package com.smr.template.infrastructure.persistence;

import org.apache.ibatis.annotations.Mapper;

/** Mapper MyBatis de {@code audit_outbox}. El SQL vive en {@code mapper/AuditOutboxMapper.xml}. */
@Mapper
public interface AuditOutboxMapper {

    int insert(AuditOutboxRow row);
}
