package com.example.busbooking.workflows.internal.catalogue;

import com.example.busbooking.catalogue.api.coordination.CatalogueUsageGuard;
import com.example.busbooking.reservation.api.coordination.TripUsageQueries;
import org.springframework.stereotype.Component;

import java.util.Collection;

/**
 * Gives Catalogue the trip-usage facts it needs to refuse in-use changes. Catalogue calls this after
 * locking the row it is changing; trip assignment locks that same row first, so check and change are atomic.
 */
@Component
class TripBackedUsageGuard implements CatalogueUsageGuard {
    private final TripUsageQueries trips;

    TripBackedUsageGuard(TripUsageQueries trips) {
        this.trips = trips;
    }

    @Override
    public boolean vehicleHasAnyTrips(long vehicleId) { return trips.vehicleHasAnyTrips(vehicleId); }

    @Override
    public boolean vehicleHasOperationalTrips(long vehicleId) { return trips.vehicleHasOperationalTrips(vehicleId); }

    @Override
    public boolean routeHasAnyTrips(long routeId) { return trips.routeHasAnyTrips(routeId); }

    @Override
    public boolean routeHasOperationalTrips(long routeId) { return trips.routeHasOperationalTrips(routeId); }

    @Override
    public boolean anyOperationalTrips(Collection<Long> vehicleIds) { return trips.anyOperationalTrips(vehicleIds); }
}
