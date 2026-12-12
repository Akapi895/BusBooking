package com.example.busbooking.catalogue.internal.domain;

import java.time.LocalDateTime;

public record Vehicle(
        Long id,
        OperatorSummary operator,
        String licensePlate,
        String vehicleType,
        int seatCapacity,
        VehicleStatus status,
        LocalDateTime createdAt) {
}
