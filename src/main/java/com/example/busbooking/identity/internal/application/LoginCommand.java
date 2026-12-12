package com.example.busbooking.identity.internal.application;

public record LoginCommand(String email, String password, String totpCode) {
    public LoginCommand(String email, String password) {
        this(email, password, null);
    }

    @Override
    public String toString() { return "LoginCommand[REDACTED]"; }
}
