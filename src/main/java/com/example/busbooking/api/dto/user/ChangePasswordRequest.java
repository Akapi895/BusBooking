package com.example.busbooking.api.dto.user;

import com.example.busbooking.api.validation.AuthField;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record ChangePasswordRequest(
        @io.swagger.v3.oas.annotations.media.Schema(requiredMode = io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = 128, format = "password", accessMode = io.swagger.v3.oas.annotations.media.Schema.AccessMode.WRITE_ONLY)
        @AuthField(AuthField.Kind.LOGIN_PASSWORD) String currentPassword,
        @io.swagger.v3.oas.annotations.media.Schema(requiredMode = io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED, minLength = 8, maxLength = 128, format = "password", accessMode = io.swagger.v3.oas.annotations.media.Schema.AccessMode.WRITE_ONLY, description = "8–128 Unicode code points, at least one A–Z and one punctuation/symbol; common passwords rejected")
        @AuthField(AuthField.Kind.REGISTER_PASSWORD) String newPassword) {
    @JsonAnySetter
    public void rejectUnknown(String name, Object value) { throw new IllegalArgumentException("Unsupported request field"); }

    @Override public String toString() { return "ChangePasswordRequest[REDACTED]"; }
}
