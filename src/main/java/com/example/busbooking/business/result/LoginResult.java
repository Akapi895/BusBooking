package com.example.busbooking.business.result;

public record LoginResult(IssuedToken token, IssuedToken refreshToken, AuthenticatedUser user) {
    public LoginResult(IssuedToken token, AuthenticatedUser user) {
        this(token, null, user);
    }

    @Override
    public String toString() { return "LoginResult[REDACTED]"; }
}
