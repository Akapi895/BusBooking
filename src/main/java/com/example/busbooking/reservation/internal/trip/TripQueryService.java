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
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<TripSnapshot> searchBookable(Collection<Long> routeIds, LocalDate departureDate,
                                                   int page, int size) {
        var now = TravelTime.now(clock);
        var items = trips.searchBookable(routeIds, departureDate, now, page, size).stream()
                .map(Trip::snapshot).toList();
        // A short page already tells the total; only count when more rows may exist.
        boolean lastPage = items.size() < size && (page == 0 || !items.isEmpty());
        long total = lastPage ? (long) page * size + items.size()
                : trips.countBookable(routeIds, departureDate, now);
        return new PageResult<>(items, page, size, total);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TripSnapshot> findTrip(long tripId) {
        return trips.findById(tripId).map(Trip::snapshot);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TripSnapshot> findTrips(Collection<Long> tripIds) {
        return trips.findAllById(tripIds).stream().map(Trip::snapshot).toList();
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<TripSnapshot> listForAdmin(Long routeId, TripStatus status, LocalDate departureDate, PageQuery page) {
        var result = trips.findForAdmin(routeId, status, departureDate, page);
        return new PageResult<>(result.items().stream().map(Trip::snapshot).toList(),
                result.page(), result.size(), result.totalElements());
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
