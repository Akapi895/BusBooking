package com.example.busbooking.identity.internal.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@io.swagger.v3.oas.annotations.media.Schema(additionalProperties = io.swagger.v3.oas.annotations.media.Schema.AdditionalPropertiesValue.FALSE)
public record TotpEnableRequest(
        @NotBlank(message = "TOTP code is required")
        @Pattern(regexp = "[0-9]{6}", message = "TOTP code must be 6 digits")
        String code) {
    @JsonAnySetter
    public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Unsupported request field");
    }

    @Override
    public String toString() { return "TotpEnableRequest[REDACTED]"; }
}
