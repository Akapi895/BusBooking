package com.example.busbooking.catalogue.api.coordination;

/**
 * Locks the catalogue rows a trip is assigned to (SELECT ... FOR NO KEY UPDATE) for the caller's transaction, so a
 * concurrent deactivation or capacity change either waits or is seen. Must run inside a transaction.
 */
public interface TripResources {
    /** @throws com.example.busbooking.platform.api.ResourceNotFoundException if the route does not exist */
    LockedRoute lockRoute(long routeId);

    /** @throws com.example.busbooking.platform.api.ResourceNotFoundException if the vehicle does not exist */
    LockedVehicle lockVehicle(long vehicleId);

    record LockedRoute(long id, boolean active) { }

    record LockedVehicle(long id, int seatCapacity, boolean active) { }
}
