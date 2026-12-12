package com.example.busbooking.identity.internal.application;

public record LoginResult(IssuedToken token, IssuedToken refreshToken, AuthenticatedUser user) {
    @Override
    public String toString() { return "LoginResult[REDACTED]"; }
}
