package com.example.busbooking.identity.internal.security;

import com.example.busbooking.identity.internal.port.TotpProvider;
import com.example.busbooking.platform.api.PayloadCipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.OptionalLong;

public final class Rfc6238TotpProvider implements TotpProvider {
    private static final char[] BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
    private static final int[] BASE32_LOOKUP = new int[128];
    private static final long PERIOD_SECONDS = 30L;
    private static final int DIGITS = 6;
    private static final int MODULUS = 1_000_000;
    private static final int SECRET_BYTES = 20;

    static {
        Arrays.fill(BASE32_LOOKUP, -1);
        for (int i = 0; i < BASE32.length; i++) {
            BASE32_LOOKUP[BASE32[i]] = i;
        }
    }

    private final SecureRandom random = new SecureRandom();
    private final PayloadCipher cipher;
    private final String issuer;

    public Rfc6238TotpProvider(PayloadCipher cipher, String issuer) {
        this.cipher = cipher;
        this.issuer = issuer;
    }

    @Override
    public String generateSecret() {
        byte[] bytes = new byte[SECRET_BYTES];
        random.nextBytes(bytes);
        return encodeBase32(bytes);
    }

    @Override
    public byte[] encryptSecret(Long userId, String secret) {
        return cipher.encrypt(secret, "totp:" + userId);
    }

    @Override
    public String decryptSecret(Long userId, byte[] encryptedSecret) {
        return cipher.decrypt(encryptedSecret, "totp:" + userId);
    }

    @Override
    public OptionalLong verifyCode(String secret, String code, Instant now) {
        if (secret == null || secret.isBlank() || code == null || !code.matches("[0-9]{6}")) {
            return OptionalLong.empty();
        }
        byte[] key = decodeBase32(secret);
        long currentStep = Math.floorDiv(now.getEpochSecond(), PERIOD_SECONDS);
        byte[] candidate = code.getBytes(StandardCharsets.US_ASCII);
        for (long offset = -1; offset <= 1; offset++) {
            long step = currentStep + offset;
            if (step < 0) continue;
            byte[] expected = generateCode(key, step).getBytes(StandardCharsets.US_ASCII);
            if (MessageDigest.isEqual(expected, candidate)) {
                return OptionalLong.of(step);
            }
        }
        return OptionalLong.empty();
    }

    @Override
    public String provisioningUri(String email, String secret) {
        String encodedIssuer = URLEncoder.encode(issuer, StandardCharsets.UTF_8).replace("+", "%20");
        String label = encodedIssuer + ":" + URLEncoder.encode(email, StandardCharsets.UTF_8);
        return "otpauth://totp/" + label + "?secret=" + secret + "&issuer=" + encodedIssuer
                + "&algorithm=SHA1&digits=" + DIGITS + "&period=" + PERIOD_SECONDS;
    }

    public static String generateCode(byte[] key, long step) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int offset = hash[hash.length - 1] & 0x0f;
            int binary = ((hash[offset] & 0x7f) << 24)
                    | ((hash[offset + 1] & 0xff) << 16)
                    | ((hash[offset + 2] & 0xff) << 8)
                    | (hash[offset + 3] & 0xff);
            return String.format("%06d", binary % MODULUS);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to compute TOTP code", exception);
        }
    }

    public static String encodeBase32(byte[] data) {
        StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
        int buffer = 0;
        int bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xff);
            bits += 8;
            while (bits >= 5) {
                bits -= 5;
                out.append(BASE32[(buffer >> bits) & 0x1f]);
            }
        }
        if (bits > 0) {
            out.append(BASE32[(buffer << (5 - bits)) & 0x1f]);
        }
        return out.toString();
    }

    public static byte[] decodeBase32(String input) {
        String normalized = input.strip().replace("=", "").toUpperCase();
        byte[] out = new byte[(normalized.length() * 5) / 8];
        int buffer = 0;
        int bits = 0;
        int pos = 0;
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            int val = c < 128 ? BASE32_LOOKUP[c] : -1;
            if (val < 0) {
                throw new IllegalArgumentException("Invalid Base32 character");
            }
            buffer = (buffer << 5) | val;
            bits += 5;
            if (bits >= 8) {
                bits -= 8;
                out[pos++] = (byte) ((buffer >> bits) & 0xff);
            }
        }
        return pos == out.length ? out : Arrays.copyOf(out, pos);
    }
}
