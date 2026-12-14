package com.example.busbooking.reservation.internal.trip;

import com.example.busbooking.reservation.api.coordination.TripUsageQueries;
import com.example.busbooking.reservation.api.read.TripReadQueries;
import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;
import com.example.busbooking.platform.api.TravelTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Service
public class TripQueryService implements TripReadQueries, TripUsageQueries {
    private final TripRepository trips;
    private final Clock clock;

    public TripQueryService(TripRepository trips, Clock clock) {
        this.trips = trips;
        this.clock = clock;
    }

    @Override
    public PageResult<TripSnapshot> searchBookable(Collection<Long> routeIds, LocalDate departureDate,
                                                   int page, int size) {
        var pagination = new PageQuery(page, size);
        var now = TravelTime.now(clock);
        return page == 0 ? trips.firstBookable(routeIds, departureDate, now, size)
                : trips.searchBookable(routeIds, departureDate, now, pagination);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TripSnapshot> findTrip(long tripId) {
        return trips.findSnapshotById(tripId);
    }

    @Override
    public List<TripSnapshot> findTrips(Collection<Long> tripIds) {
        return trips.findSnapshotsByIdIn(tripIds);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<TripSnapshot> listForAdmin(Long routeId, TripStatus status, LocalDate departureDate, PageQuery page) {
        return trips.findForAdmin(routeId, status, departureDate, page);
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
