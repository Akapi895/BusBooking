package com.example.busbooking.identity.internal.port;

public interface VerificationCodeProvider {
    String generate();
    String digest(String email, String code);
}
