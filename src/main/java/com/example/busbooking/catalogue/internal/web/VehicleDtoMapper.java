package com.example.busbooking.catalogue.internal.web;

import com.example.busbooking.catalogue.internal.domain.Vehicle;
import org.springframework.stereotype.Component;

@Component
public class VehicleDtoMapper {
    public VehicleResponse toResponse(Vehicle vehicle) {
        return new VehicleResponse(vehicle.id(),
                new VehicleResponse.OperatorDetails(vehicle.operator().id(), vehicle.operator().name()),
                vehicle.licensePlate(), vehicle.vehicleType(), vehicle.seatCapacity(),
                vehicle.status(), vehicle.createdAt());
    }
}
