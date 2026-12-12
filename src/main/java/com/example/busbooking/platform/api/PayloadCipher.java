package com.example.busbooking.platform.api;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * AES-256-GCM with associated data, for small secrets stored at rest (queued notification payloads,
 * TOTP secrets). Format: 12-byte random nonce followed by ciphertext and tag. Not a Spring bean: each module
 * builds its own instance from its own configured key.
 */
public final class PayloadCipher {
    private static final int NONCE_BYTES = 12;
    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;

    public PayloadCipher(String secret) {
        byte[] decoded = Base64.getDecoder().decode(secret);
        if (decoded.length != 32) throw new IllegalArgumentException("OTP_OUTBOX_SECRET must encode 32 bytes");
        key = new SecretKeySpec(decoded, "AES");
    }

    public byte[] encrypt(String plaintext, String associatedData) {
        return encrypt(plaintext.getBytes(StandardCharsets.UTF_8), associatedData);
    }

    public String decrypt(byte[] payload, String associatedData) {
        return new String(decryptBytes(payload, associatedData), StandardCharsets.UTF_8);
    }

    public byte[] encrypt(byte[] plaintext, String associatedData) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        byte[] encrypted = transform(Cipher.ENCRYPT_MODE, nonce, associatedData, plaintext);
        byte[] payload = Arrays.copyOf(nonce, nonce.length + encrypted.length);
        System.arraycopy(encrypted, 0, payload, nonce.length, encrypted.length);
        return payload;
    }

    public byte[] decryptBytes(byte[] payload, String associatedData) {
        byte[] nonce = Arrays.copyOf(payload, NONCE_BYTES);
        return transform(Cipher.DECRYPT_MODE, nonce, associatedData,
                Arrays.copyOfRange(payload, NONCE_BYTES, payload.length));
    }

    private byte[] transform(int mode, byte[] nonce, String associatedData, byte[] data) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, key, new GCMParameterSpec(128, nonce));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to process encrypted payload", exception);
        }
    }
}
