package com.example.busbooking.identity.internal.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;

@io.swagger.v3.oas.annotations.media.Schema(additionalProperties = io.swagger.v3.oas.annotations.media.Schema.AdditionalPropertiesValue.FALSE)
public record ResendVerificationRequest(
        @AuthField(AuthField.Kind.EMAIL) String email) {
    @JsonAnySetter
    public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Unsupported request field");
    }

    @Override public String toString() { return "ResendVerificationRequest[REDACTED]"; }
}
