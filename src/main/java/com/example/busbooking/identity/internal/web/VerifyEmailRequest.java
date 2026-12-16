package com.example.busbooking.identity.internal.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;

@io.swagger.v3.oas.annotations.media.Schema(additionalProperties = io.swagger.v3.oas.annotations.media.Schema.AdditionalPropertiesValue.FALSE)
public record VerifyEmailRequest(
        @io.swagger.v3.oas.annotations.media.Schema(requiredMode = io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = 100)
        @AuthField(AuthField.Kind.EMAIL) String email,
        @jakarta.validation.constraints.NotNull
        @jakarta.validation.constraints.Pattern(regexp = "[0-9]{8}", message = "Code must contain eight digits") String code,
        @io.swagger.v3.oas.annotations.media.Schema(requiredMode = io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = 128, format = "password", accessMode = io.swagger.v3.oas.annotations.media.Schema.AccessMode.WRITE_ONLY, description = "The password chosen at registration")
        @AuthField(AuthField.Kind.LOGIN_PASSWORD) String password) {
    @JsonAnySetter
    public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Unsupported request field");
    }

    @Override public String toString() { return "VerifyEmailRequest[REDACTED]"; }
}
