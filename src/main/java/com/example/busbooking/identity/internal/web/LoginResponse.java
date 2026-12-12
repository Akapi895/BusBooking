package com.example.busbooking.identity.internal.web;


public record LoginResponse(String token, String tokenType, long expiresIn,
                            Long refreshExpiresIn, UserResponse user) {
    @Override public String toString() { return "LoginResponse[REDACTED]"; }
}
