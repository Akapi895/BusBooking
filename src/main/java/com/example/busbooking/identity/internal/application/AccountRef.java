package com.example.busbooking.identity.internal.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Pseudonymous account reference for audit events: correlates attempts on one email without storing it. */
final class AccountRef {
    private AccountRef() { }

    static String of(String rawEmail) {
        try {
            String email = AuthInputPolicy.email(rawEmail);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(email.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 12);
        } catch (RuntimeException invalid) {
            return "invalid";
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
