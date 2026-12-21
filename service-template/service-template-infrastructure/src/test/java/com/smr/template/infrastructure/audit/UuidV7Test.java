package com.smr.template.infrastructure.audit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UuidV7Test {

    @Test
    void shouldGenerateVersionSevenUuid() {
        assertThat(UuidV7.next().version()).isEqualTo(7);
    }

    @Test
    void shouldGenerateRfcVariantUuid() {
        assertThat(UuidV7.next().variant()).isEqualTo(2);
    }
}
