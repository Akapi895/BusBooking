package com.example.busbooking.reservation.internal.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@Schema(additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record BookingRequest(
        @NotNull @Positive Long tripId,
        @NotBlank @Size(max = 100) String passengerName,
        @NotBlank @Size(max = 20) String passengerPhone,
        @Min(1) int quantity
) {
    /** Rejects unknown fields (for example a price or user ID) instead of silently dropping them. */
    @JsonAnySetter
    public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("Unsupported request field");
    }
}
