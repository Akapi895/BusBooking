package com.example.busbooking.reservation.internal.trip;

import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TripRepository {
    PageResult<TripSnapshot> findForAdmin(Long routeId, TripStatus status, LocalDate departureDate, PageQuery page);

    Trip save(Trip trip);

    /** The first page and exact total share one statement snapshot. */
    PageResult<TripSnapshot> firstBookable(Collection<Long> routeIds, LocalDate departureDate,
                                           LocalDateTime now, int size);

    /** Later pages use the closer end of the index. Null route IDs include every route. */
    PageResult<TripSnapshot> searchBookable(Collection<Long> routeIds, LocalDate departureDate,
                                            LocalDateTime now, PageQuery page);

    Optional<TripSnapshot> findSnapshotById(Long tripId);

    List<TripSnapshot> findSnapshotsByIdIn(Collection<Long> tripIds);

    Optional<Trip> findByIdForUpdate(Long tripId);

    boolean hasOverlappingTrip(Long excludedId, Long vehicleId, LocalDateTime departure, LocalDateTime arrival);

    void advanceLifecycle(LocalDateTime now);

    boolean vehicleHasAnyTrips(long vehicleId);

    boolean vehicleHasOperationalTrips(long vehicleId);

    boolean routeHasAnyTrips(long routeId);

    boolean routeHasOperationalTrips(long routeId);

    boolean anyOperationalTrips(Collection<Long> vehicleIds);
}
