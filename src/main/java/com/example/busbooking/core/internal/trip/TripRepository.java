package com.example.busbooking.core.internal.trip;

import com.example.busbooking.core.api.read.TripStatus;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TripRepository {
    PageResult<Trip> findForAdmin(Long routeId, TripStatus status, LocalDate departureDate, PageQuery page);

    Trip save(Trip trip);

    /** @param routeIds routes to include, or {@code null} for every route */
    List<Trip> searchBookable(Collection<Long> routeIds, LocalDate departureDate, LocalDateTime now, int page, int size);

    long countBookable(Collection<Long> routeIds, LocalDate departureDate, LocalDateTime now);

    Optional<Trip> findById(Long tripId);

    Optional<Trip> findByIdForUpdate(Long tripId);

    Optional<SeatReservation> reserveSeats(Long tripId, int quantity, LocalDateTime now);

    Optional<Trip> findReservationForUpdate(Long tripId);

    boolean hasOverlappingTrip(Long excludedId, Long vehicleId, LocalDateTime departure, LocalDateTime arrival);

    void advanceLifecycle(LocalDateTime now);

    boolean updateAvailableSeats(Long tripId, int seatDelta);

    boolean vehicleHasAnyTrips(long vehicleId);

    boolean vehicleHasOperationalTrips(long vehicleId);

    boolean routeHasAnyTrips(long routeId);

    boolean routeHasOperationalTrips(long routeId);

    boolean anyOperationalTrips(Collection<Long> vehicleIds);

    record SeatReservation(BigDecimal price, LocalDateTime departureTime) { }
}
