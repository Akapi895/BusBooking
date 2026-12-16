package com.example.busbooking.identity.internal.application;

public record VerifyEmailCommand(String email, String code, String password) {
    @Override
    public String toString() { return "VerifyEmailCommand[REDACTED]"; }
}
