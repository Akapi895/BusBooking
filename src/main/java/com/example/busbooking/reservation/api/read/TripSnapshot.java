package com.example.busbooking.reservation.api.read;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Immutable public view of a trip; route and vehicle are referenced by ID only. */
public record TripSnapshot(Long id, Long routeId, Long vehicleId, LocalDateTime departureTime,
                           LocalDateTime arrivalTime, BigDecimal price, int availableSeats, TripStatus status) {
}
