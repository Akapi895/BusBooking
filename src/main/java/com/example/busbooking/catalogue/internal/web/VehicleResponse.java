package com.example.busbooking.catalogue.internal.web;

import com.example.busbooking.catalogue.internal.domain.VehicleStatus;
import java.time.LocalDateTime;

public record VehicleResponse(
        Long id,
        OperatorDetails operator,
        String licensePlate,
        String vehicleType,
        int seatCapacity,
        VehicleStatus status,
        LocalDateTime createdAt) {
    public record OperatorDetails(Long id, String name) {}
}
