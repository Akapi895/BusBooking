package com.example.busbooking.discovery.api;

import com.example.busbooking.reservation.api.read.TripStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Full trip representation, including route and vehicle details. */
public record TripView(
        Long id,
        Long routeId,
        Long vehicleId,
        RouteDetails route,
        VehicleDetails vehicle,
        String origin,
        String destination,
        String vehicleType,
        String operatorName,
        LocalDateTime departureTime,
        LocalDateTime arrivalTime,
        BigDecimal price,
        int availableSeats,
        TripStatus status
) {
    public record RouteDetails(String origin, String destination, int estimatedDurationMinutes) { }

    public record VehicleDetails(String vehicleType, int seatCapacity, String operatorName) { }
}
