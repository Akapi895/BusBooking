package com.example.busbooking.reservation.api.read;

import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Read-only trip queries. Seat counts come straight from the canonical row; callers must not cache them for writes. */
public interface TripReadQueries {
    /**
     * Upcoming trips that still have seats, ordered by departure time then ID.
     *
     * @param routeIds routes to include, or {@code null} for every route
     */
    PageResult<TripSnapshot> searchBookable(Collection<Long> routeIds, LocalDate departureDate, int page, int size);

    Optional<TripSnapshot> findTrip(long tripId);

    /** Includes past and cancelled trips, independently of bookability. */
    List<TripSnapshot> findTrips(Collection<Long> tripIds);

    /** Trips in any state for the admin list, ordered by departure time then ID. */
    PageResult<TripSnapshot> listForAdmin(Long routeId, TripStatus status, LocalDate departureDate, PageQuery page);
}
