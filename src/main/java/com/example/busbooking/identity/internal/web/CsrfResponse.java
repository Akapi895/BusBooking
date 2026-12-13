package com.example.busbooking.identity.internal.web;

import io.swagger.v3.oas.annotations.media.Schema;

public record CsrfResponse(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String token) {
    @Override public String toString() { return "CsrfResponse[REDACTED]"; }
}
