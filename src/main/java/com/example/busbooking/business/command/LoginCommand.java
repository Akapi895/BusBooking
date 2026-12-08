package com.example.busbooking.business.command;

public record LoginCommand(String email, String password, String totpCode) {
    public LoginCommand(String email, String password) {
        this(email, password, null);
    }

    @Override
    public String toString() { return "LoginCommand[REDACTED]"; }
}
