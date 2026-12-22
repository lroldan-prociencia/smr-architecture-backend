package com.smr.template.architecture.fixture.infrastructure;

import com.smr.template.architecture.fixture.domain.port.SampleRepository;

/** Adaptador de muestra que no audita ni está exento: la regla opt-out debe rechazarlo. */
public class UnauditedSampleAdapter implements SampleRepository {

    @Override
    public void save(String sample) {
        // Sin auditoría a propósito.
    }
}
