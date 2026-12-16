package com.example.busbooking.reservation.api.commands;

import com.example.busbooking.reservation.api.read.TripSnapshot;

import java.util.function.Supplier;

/**
 * Trip mutations. Every method joins the caller's transaction. Creating a trip locks its route and vehicle
 * first; changing one locks the trip row first, then route and vehicle. Booking rows always come after their trip.
 */
public interface TripCommands {
    TripSnapshot create(SaveTripCommand command, AssignedVehicle vehicle);

    /** Invokes the assignment once, under the trip lock, to acquire the route and vehicle locks in order. */
    TripSnapshot update(long tripId, SaveTripCommand command, Supplier<AssignedVehicle> assignVehicle);

    /** Cancels held bookings, moves confirmed ones to REFUND_PENDING and returns the seats; idempotent. */
    TripCancellation cancel(long tripId);
}
