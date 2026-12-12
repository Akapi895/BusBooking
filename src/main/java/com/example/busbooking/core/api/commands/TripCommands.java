package com.example.busbooking.core.api.commands;

import com.example.busbooking.core.api.read.TripSnapshot;

/**
 * Trip mutations. Every method joins the caller's transaction; the caller locks catalogue rows first when it
 * needs them, so the lock order stays catalogue row, then trip row, then booking rows.
 */
public interface TripCommands {
    /** Locks a trip that may still change and fails with 404 or 409 otherwise. */
    void lockChangeableTrip(long tripId);

    TripSnapshot create(SaveTripCommand command, AssignedVehicle vehicle);

    TripSnapshot update(long tripId, SaveTripCommand command, AssignedVehicle vehicle);

    /** Cancels held bookings, moves confirmed ones to REFUND_PENDING and returns the seats; idempotent. */
    TripCancellation cancel(long tripId);
}
