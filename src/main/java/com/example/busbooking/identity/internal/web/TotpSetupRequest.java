package com.example.busbooking.identity.internal.web;

import com.example.busbooking.identity.internal.application.AuthInputPolicy;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record TotpSetupRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = AuthInputPolicy.MAX_PASSWORD_CODE_POINTS,
                format = "password", accessMode = Schema.AccessMode.WRITE_ONLY)
        @AuthField(AuthField.Kind.LOGIN_PASSWORD) String currentPassword,
        @Schema(minLength = 6, maxLength = 6)
        @Pattern(regexp = "[0-9]{6}", message = "TOTP code must be 6 digits")
        String code,
        @Schema(minLength = 24, maxLength = 24, format = "password", accessMode = Schema.AccessMode.WRITE_ONLY,
                description = "One-time code from the operator; required for the first enrolment")
        @Pattern(regexp = "[0-9A-Fa-f]{24}", message = "Setup code must be 24 hexadecimal characters")
        String setupCode) {
    @JsonAnySetter
    public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Unsupported request field");
    }

    @Override
    public String toString() { return "TotpSetupRequest[REDACTED]"; }
}
