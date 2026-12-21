package com.smr.template.infrastructure.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import org.junit.jupiter.api.Test;

class AuditPayloadCipherTest {

    private final AuditPayloadCipher cipher = new AuditPayloadCipher(AuditTestKeys.KEY_PAIR.getPublic(), "1");

    @Test
    void shouldBeDecryptableWithPrivateKeyOfAuditMonitoring() throws GeneralSecurityException {
        AuditPayloadCipher.ProtectedBlock block = cipher.encrypt("{\"sourceIp\":\"10.0.0.1\"}".getBytes(StandardCharsets.UTF_8),
                "entry-1");

        assertThat(AuditTestKeys.decrypt(block, "entry-1")).isEqualTo("{\"sourceIp\":\"10.0.0.1\"}");
    }

    @Test
    void shouldRejectDecryptionWhenAssociatedEntryIdDiffers() {
        AuditPayloadCipher.ProtectedBlock block = cipher.encrypt("x".getBytes(StandardCharsets.UTF_8), "entry-1");

        assertThatThrownBy(() -> AuditTestKeys.decrypt(block, "entry-2")).isInstanceOf(GeneralSecurityException.class);
    }

    @Test
    void shouldCarryKeyVersionForRotation() {
        AuditPayloadCipher.ProtectedBlock block = cipher.encrypt("x".getBytes(StandardCharsets.UTF_8), "entry-1");

        assertThat(block.keyVersion()).isEqualTo("1");
    }
}
