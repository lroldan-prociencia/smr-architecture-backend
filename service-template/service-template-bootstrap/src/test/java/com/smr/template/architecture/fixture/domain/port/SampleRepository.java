package com.smr.template.architecture.fixture.domain.port;

/** Puerto de repositorio de muestra para probar la regla de auditoría opt-out (ADR-026 §3.6). */
public interface SampleRepository {

    void save(String sample);
}
