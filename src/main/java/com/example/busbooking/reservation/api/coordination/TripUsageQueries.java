package com.example.busbooking.reservation.api.coordination;

import java.util.Collection;

/**
 * Whether catalogue entries are referenced by trips. Call inside the transaction that holds the catalogue row
 * lock: trip assignment locks the same row first, so the answer cannot go stale before that transaction ends.
 */
public interface TripUsageQueries {
    boolean vehicleHasAnyTrips(long vehicleId);

    boolean vehicleHasOperationalTrips(long vehicleId);

    boolean routeHasAnyTrips(long routeId);

    boolean routeHasOperationalTrips(long routeId);

    boolean anyOperationalTrips(Collection<Long> vehicleIds);
}
