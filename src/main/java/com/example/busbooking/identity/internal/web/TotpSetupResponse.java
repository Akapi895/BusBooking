package com.example.busbooking.identity.internal.web;

public record TotpSetupResponse(String secret, String otpauthUri) {
    @Override
    public String toString() { return "TotpSetupResponse[REDACTED]"; }
}
