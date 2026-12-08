package com.example.busbooking.api.dto.auth;

public record TotpSetupResponse(String secret, String otpauthUri) {
    @Override
    public String toString() { return "TotpSetupResponse[REDACTED]"; }
}
