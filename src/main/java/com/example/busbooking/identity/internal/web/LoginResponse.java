package com.example.busbooking.identity.internal.web;

import io.swagger.v3.oas.annotations.media.Schema;

public record LoginResponse(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String token,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String tokenType,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long expiresIn,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long refreshExpiresIn,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UserResponse user) {
    @Override public String toString() { return "LoginResponse[REDACTED]"; }
}
