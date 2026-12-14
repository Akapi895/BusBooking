package com.example.busbooking.reservation.internal.inventory;

import com.example.busbooking.reservation.api.read.TripStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

/** Booking acquires the trip row before touching bookings, in the same transaction. */
public interface SeatInventory {
    record SeatReservation(BigDecimal price, LocalDateTime departureTime) { }
    record SeatState(TripStatus status, LocalDateTime departureTime, int availableSeats, int seatCapacity) { }

    Optional<SeatReservation> reserveSeats(Long tripId, int quantity, LocalDateTime now);
    Optional<SeatState> readSeats(Long tripId);
    Optional<SeatState> lockSeats(Long tripId);
    boolean restoreSeats(Long tripId, int quantity);
}
