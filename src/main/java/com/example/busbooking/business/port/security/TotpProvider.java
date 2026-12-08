package com.example.busbooking.business.port.security;

import java.time.Instant;
import java.util.OptionalLong;

public interface TotpProvider {
    String generateSecret();

    byte[] encryptSecret(Long userId, String secret);

    String decryptSecret(Long userId, byte[] encryptedSecret);

    OptionalLong verifyCode(String secret, String code, Instant now);

    String provisioningUri(String email, String secret);
}
