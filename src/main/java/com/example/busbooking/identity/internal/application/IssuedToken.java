package com.example.busbooking.identity.internal.application;

public record IssuedToken(String value, long expiresInSeconds) {
    public IssuedToken {
        if (value == null || value.isBlank() || expiresInSeconds <= 0) {
            throw new IllegalArgumentException("Invalid issued token");
        }
    }

    @Override
    public String toString() { return "IssuedToken[REDACTED]"; }
}
