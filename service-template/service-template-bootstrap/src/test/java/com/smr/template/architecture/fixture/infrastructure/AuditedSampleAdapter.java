package com.smr.template.architecture.fixture.infrastructure;

import com.smr.template.architecture.fixture.domain.port.SampleRepository;
import com.smr.template.domain.port.AuditTrail;

/** Adaptador de muestra que audita con {@link AuditTrail}: cumple la regla opt-out. */
public class AuditedSampleAdapter implements SampleRepository {

    private final AuditTrail auditTrail;

    public AuditedSampleAdapter(AuditTrail auditTrail) {
        this.auditTrail = auditTrail;
    }

    @Override
    public void save(String sample) {
        // El adaptador real llamaría a auditTrail.record(...) después del cambio.
    }

    AuditTrail auditTrail() {
        return auditTrail;
    }
}
