package com.smr.template.infrastructure.audit;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.MGF1ParameterSpec;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;

/** Par de claves de prueba y descifrado como lo hará M0, para verificar el formato del bloque {@code protected}. */
final class AuditTestKeys {

    static final KeyPair KEY_PAIR = generate();

    private AuditTestKeys() {
    }

    static String decrypt(AuditPayloadCipher.ProtectedBlock block, String associatedData) throws GeneralSecurityException {
        Base64.Decoder base64 = Base64.getDecoder();
        Cipher rsa = Cipher.getInstance("RSA/ECB/OAEPPadding");
        rsa.init(Cipher.DECRYPT_MODE, KEY_PAIR.getPrivate(),
                new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        byte[] contentKey = rsa.doFinal(base64.decode(block.encryptedKey()));
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(contentKey, "AES"),
                new GCMParameterSpec(128, base64.decode(block.iv())));
        aes.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
        return new String(aes.doFinal(base64.decode(block.ciphertext())), StandardCharsets.UTF_8);
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
