package com.example.busbooking.identity.internal.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record ResetPasswordRequest(
        @io.swagger.v3.oas.annotations.media.Schema(requiredMode = io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = 100)
        @AuthField(AuthField.Kind.EMAIL) String email,
        @jakarta.validation.constraints.NotNull
        @jakarta.validation.constraints.Pattern(regexp = "[0-9]{8}", message = "Code must contain eight digits") String code,
        @io.swagger.v3.oas.annotations.media.Schema(requiredMode = io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED, minLength = 12, maxLength = 128, format = "password", accessMode = io.swagger.v3.oas.annotations.media.Schema.AccessMode.WRITE_ONLY, description = "12–128 Unicode code points; about 10,000 common passwords rejected")
        @AuthField(AuthField.Kind.REGISTER_PASSWORD) String newPassword) {
    @JsonAnySetter
    public void rejectUnknown(String name, Object value) { throw new IllegalArgumentException("Unsupported request field"); }

    @Override public String toString() { return "ResetPasswordRequest[REDACTED]"; }
}
