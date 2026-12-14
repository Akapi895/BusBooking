package com.example.busbooking.discovery.api;

import com.example.busbooking.reservation.api.read.TripStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** A trip with its route and vehicle details; the JSON shape of every trip the API returns. */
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
