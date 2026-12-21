package com.smr.template.infrastructure.persistence;

import com.smr.template.application.audit.AuditContext;
import com.smr.template.domain.port.AuditEntry;
import com.smr.template.domain.port.AuditTrail;
import com.smr.template.infrastructure.audit.AuditMessageFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adaptador de {@link AuditTrail} (ADR-026 §3.5.1): guarda el {@code DATA_CHANGE} cifrado en {@code outbox_events}
 * del esquema propio, en la transacción del cambio ({@code MANDATORY}: sin transacción en curso, falla). Si la
 * transacción se revierte, no queda entrada. El relay del outbox lo publica en {@code smr.<api>.audit}.
 *
 * <p>Sin triggers ni interceptores de MyBatis: lo llama explícitamente el adaptador de persistencia del agregado.
 */
@Component
@RequiredArgsConstructor
public class OutboxAuditTrail implements AuditTrail {

    private final AuditMessageFactory auditMessageFactory;
    private final OutboxEventMapper outboxEventMapper;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditEntry entry) {
        AuditContext context = AuditContext.current();
        if (!entry.hasChanges()) {
            return;
        }
        auditMessageFactory.dataChange(entry, context).ifPresent(outboxEventMapper::insert);
    }
}
