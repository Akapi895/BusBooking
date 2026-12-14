package com.example.busbooking.catalogue.api.coordination;

import java.util.Collection;

/**
 * Whether catalogue entries are still used by trips. Catalogue owns the rules (what may not change while in
 * use); Workflows supply the facts from Reservation. Catalogue calls it after locking the row it is about to change,
 * inside the same transaction.
 */
public interface CatalogueUsageGuard {
    boolean vehicleHasAnyTrips(long vehicleId);

    boolean vehicleHasOperationalTrips(long vehicleId);

    boolean routeHasAnyTrips(long routeId);

    boolean routeHasOperationalTrips(long routeId);

    boolean anyOperationalTrips(Collection<Long> vehicleIds);
}
