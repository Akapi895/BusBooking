package com.example.busbooking.catalogue.api.read;

public record VehicleSummary(
        String vehicleType,
        int seatCapacity,
        String operatorName
) {
}
