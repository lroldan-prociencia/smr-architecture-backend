package com.smr.template.infrastructure.audit;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import org.springframework.core.io.Resource;

/**
 * Cifrado híbrido del bloque {@code protected} del mensaje de auditoría (ADR-026 §3.4):
 * <ol>
 *   <li>una clave AES-256 nueva por mensaje cifra el contenido con AES-GCM (IV de 12 bytes, etiqueta de 128 bits),
 *       con el {@code auditEntryId} como datos asociados (AAD);</li>
 *   <li>esa clave se envuelve con la clave pública RSA de M0 (RSA-OAEP con SHA-256 y MGF1-SHA-256).</li>
 * </ol>
 * La API solo tiene la clave pública: ni ella, ni el broker, ni una DLQ pueden leer el contenido.
 */
public final class AuditPayloadCipher {

    static final String KEY_ALGORITHM = "RSA-OAEP-256";
    static final String CONTENT_ALGORITHM = "A256GCM";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final OAEPParameterSpec OAEP_SHA256 = new OAEPParameterSpec("SHA-256", "MGF1",
            MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);

    private final PublicKey publicKey;
    private final String keyVersion;
    private final SecureRandom random = new SecureRandom();

    public AuditPayloadCipher(PublicKey publicKey, String keyVersion) {
        this.publicKey = publicKey;
        this.keyVersion = keyVersion;
    }

    /** Lee la clave pública de M0 en PEM ({@code -----BEGIN PUBLIC KEY-----}). Falla al arrancar si no es válida. */
    public static AuditPayloadCipher fromPem(Resource pem, String keyVersion) {
        try (InputStream input = pem.getInputStream()) {
            String base64 = new String(input.readAllBytes(), StandardCharsets.US_ASCII)
                    .replaceAll("-----(BEGIN|END) PUBLIC KEY-----", "")
                    .replaceAll("\\s", "");
            PublicKey key = KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
            return new AuditPayloadCipher(key, keyVersion);
        } catch (IOException | GeneralSecurityException | IllegalArgumentException exception) {
            throw new IllegalStateException("No se pudo leer la clave pública de auditoría (smr.audit.public-key-location).",
                    exception);
        }
    }

    public ProtectedBlock encrypt(byte[] plaintext, String associatedData) {
        try {
            KeyGenerator generator = KeyGenerator.getInstance("AES");
            generator.init(256, random);
            SecretKey contentKey = generator.generateKey();

            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(Cipher.ENCRYPT_MODE, contentKey, new GCMParameterSpec(TAG_BITS, iv));
            aes.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            byte[] ciphertext = aes.doFinal(plaintext);

            Cipher rsa = Cipher.getInstance("RSA/ECB/OAEPPadding");
            rsa.init(Cipher.ENCRYPT_MODE, publicKey, OAEP_SHA256);
            byte[] encryptedKey = rsa.doFinal(contentKey.getEncoded());

            Base64.Encoder base64 = Base64.getEncoder();
            return new ProtectedBlock(keyVersion, KEY_ALGORITHM, CONTENT_ALGORITHM, base64.encodeToString(encryptedKey),
                    base64.encodeToString(iv), base64.encodeToString(ciphertext));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("No se pudo cifrar la entrada de auditoría.", exception);
        }
    }

    /**
     * Bloque {@code protected} del mensaje {@code audit-entry.v1}, en Base64.
     *
     * @param keyVersion versión de la clave pública de M0
     * @param keyAlgorithm algoritmo de envoltura de la clave ({@code RSA-OAEP-256})
     * @param contentAlgorithm algoritmo del contenido ({@code A256GCM})
     * @param encryptedKey clave AES envuelta con la clave pública de M0
     * @param iv vector de inicialización de AES-GCM
     * @param ciphertext contenido cifrado seguido de la etiqueta GCM
     */
    public record ProtectedBlock(String keyVersion, String keyAlgorithm, String contentAlgorithm, String encryptedKey,
            String iv, String ciphertext) {
    }
}
