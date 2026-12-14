package com.example.busbooking.reservation.api.commands;

import com.example.busbooking.reservation.api.read.TripSnapshot;

/**
 * Trip mutations. Every method joins the caller's transaction. Creating a trip locks its route and vehicle
 * first; changing one locks the trip row first, then route and vehicle. Booking rows always come after their trip.
 */
public interface TripCommands {
    /** Locks a trip that may still change and fails with 404 or 409 otherwise. */
    void lockChangeableTrip(long tripId);

    TripSnapshot create(SaveTripCommand command, AssignedVehicle vehicle);

    TripSnapshot update(long tripId, SaveTripCommand command, AssignedVehicle vehicle);

    /** Cancels held bookings, moves confirmed ones to REFUND_PENDING and returns the seats; idempotent. */
    TripCancellation cancel(long tripId);
}
