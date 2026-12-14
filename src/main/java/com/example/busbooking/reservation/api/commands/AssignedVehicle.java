package com.example.busbooking.reservation.api.commands;

/**
 * The vehicle a workflow has locked and verified as active for a trip. Its capacity becomes the trip's
 * own seat capacity; later catalogue edits never change a trip's inventory.
 */
public record AssignedVehicle(long vehicleId, int seatCapacity) {
    public AssignedVehicle {
        if (seatCapacity <= 0) throw new IllegalArgumentException("seatCapacity must be positive");
    }
}
