package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.catalogue.internal.domain.VehicleStatus;



public record SaveVehicleCommand(
        Long operatorId,
        String licensePlate,
        String vehicleType,
        Integer seatCapacity,
        VehicleStatus status) {
}
