package com.example.busbooking.identity.internal.web;

import io.swagger.v3.oas.annotations.media.Schema;

public record TotpSetupResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String secret,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String otpauthUri) {
    @Override
    public String toString() { return "TotpSetupResponse[REDACTED]"; }
}
