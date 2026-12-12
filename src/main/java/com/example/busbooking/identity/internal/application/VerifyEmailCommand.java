package com.example.busbooking.identity.internal.application;

public record VerifyEmailCommand(String email, String code) {
    @Override
    public String toString() { return "VerifyEmailCommand[REDACTED]"; }
}
