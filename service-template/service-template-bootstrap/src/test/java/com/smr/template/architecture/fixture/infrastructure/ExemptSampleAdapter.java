package com.smr.template.architecture.fixture.infrastructure;

import com.smr.template.architecture.fixture.domain.port.SampleRepository;
import com.smr.template.infrastructure.audit.AuditExempt;
import com.smr.template.infrastructure.audit.AuditExempt.Reason;

/** Adaptador de muestra exento con causa admitida: cumple la regla opt-out sin auditar. */
@AuditExempt(reason = Reason.SYNCHRONIZED_COPY, detail = "Copia de muestra de un dato cuyo dueño es otro sistema.")
public class ExemptSampleAdapter implements SampleRepository {

    @Override
    public void save(String sample) {
        // Copia sincronizada: la audita su dueño.
    }
}
