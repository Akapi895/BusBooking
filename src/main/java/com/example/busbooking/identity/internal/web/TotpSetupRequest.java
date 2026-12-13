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
        String code) {
    @JsonAnySetter
    public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Unsupported request field");
    }

    @Override
    public String toString() { return "TotpSetupRequest[REDACTED]"; }
}
