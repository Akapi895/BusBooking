package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.reservation.internal.inventory.SeatInventory;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;
import com.example.busbooking.reservation.internal.trip.Trip;
import com.example.busbooking.reservation.internal.trip.TripConflictException;
import com.example.busbooking.reservation.internal.trip.TripRepository;
import com.example.busbooking.platform.api.ConstraintViolations;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Component
public class TripRepositoryAdapter implements TripRepository, SeatInventory {

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    private final SpringDataTripRepository springDataTripRepository;
    private final TripPersistenceMapper tripPersistenceMapper;
    private final JdbcTemplate jdbc;

    public TripRepositoryAdapter(
            SpringDataTripRepository springDataTripRepository,
            TripPersistenceMapper tripPersistenceMapper,
            JdbcTemplate jdbc) {
        this.springDataTripRepository = springDataTripRepository;
        this.tripPersistenceMapper = tripPersistenceMapper;
        this.jdbc = jdbc;
    }

    @Override
    public PageResult<Trip> findForAdmin(Long routeId, TripStatus status, LocalDate departureDate, PageQuery page) {
        var result = springDataTripRepository.findForAdmin(routeId, status,
                departureDate == null ? null : departureDate.atStartOfDay(),
                departureDate == null ? null : departureDate.plusDays(1).atStartOfDay(),
                routeId == null, status == null, departureDate == null, PageRequest.of(page.page(), page.size()));
        return new PageResult<>(result.map(tripPersistenceMapper::toDomain).getContent(),
                page.page(), page.size(), result.getTotalElements());
    }

    @Override
    public List<Trip> findAllById(Collection<Long> tripIds) {
        return springDataTripRepository.findAllById(tripIds).stream().map(tripPersistenceMapper::toDomain).toList();
    }

    @Override
    public Trip save(Trip trip) {
        TripEntity entity = trip.getId() == null ? new TripEntity()
                : springDataTripRepository.findById(trip.getId()).orElseThrow();
        entity.updateDetails(trip.getRouteId(), trip.getVehicleId(), trip.getDepartureTime(),
                trip.getArrivalTime(), trip.getPrice(), trip.getAvailableSeats(), trip.getSeatCapacity(),
                trip.getStatus());
        try {
            entity = springDataTripRepository.saveAndFlush(entity);
        } catch (DataIntegrityViolationException failure) {
            if (ConstraintViolations.violates(failure, "trips_vehicle_schedule_no_overlap")) {
                throw new TripConflictException("Vehicle is assigned to an overlapping trip");
            }
            throw failure;
        }
        // Refresh only this trip so database defaults (created_at) are visible without clearing other work.
        entityManager.refresh(entity);
        return tripPersistenceMapper.toDomain(entity);
    }

    @Override
    public List<Trip> searchBookable(Collection<Long> routeIds, LocalDate departureDate, LocalDateTime now,
                                     int page, int size) {
        if (routeIds != null && routeIds.isEmpty()) return List.of();
        return springDataTripRepository.searchBookable(routeIds == null ? List.of(-1L) : routeIds, routeIds == null,
                        departureDate == null ? now : departureDate.atStartOfDay(),
                        departureDate == null ? now : departureDate.plusDays(1).atStartOfDay(),
                        departureDate == null, now, PageRequest.of(page, size)).stream()
                .map(tripPersistenceMapper::toDomain)
                .toList();
    }

    @Override
    public Optional<Trip> findById(Long tripId) {
        return springDataTripRepository.findById(tripId).map(tripPersistenceMapper::toDomain);
    }

    @Override
    public long countBookable(Collection<Long> routeIds, LocalDate departureDate, LocalDateTime now) {
        if (routeIds != null && routeIds.isEmpty()) return 0;
        return springDataTripRepository.countBookable(routeIds == null ? List.of(-1L) : routeIds, routeIds == null,
                departureDate == null ? now : departureDate.atStartOfDay(),
                departureDate == null ? now : departureDate.plusDays(1).atStartOfDay(),
                departureDate == null, now);
    }

    @Override
    public Optional<Trip> findByIdForUpdate(Long tripId) {
        return springDataTripRepository.findByIdForUpdate(tripId)
                .map(tripPersistenceMapper::toDomain);
    }

    @Override
    public Optional<SeatState> readSeats(Long tripId) {
        return findById(tripId).map(this::seatState);
    }

    @Override
    public Optional<SeatState> lockSeats(Long tripId) {
        return findByIdForUpdate(tripId).map(this::seatState);
    }

    private SeatState seatState(Trip trip) {
        return new SeatState(trip.getStatus(), trip.getDepartureTime(), trip.getAvailableSeats(), trip.getSeatCapacity());
    }

    @Override
    public Optional<SeatReservation> reserveSeats(Long tripId, int quantity, LocalDateTime now) {
        if (quantity <= 0) throw new IllegalArgumentException("Reservation must be positive");
        return jdbc.query("""
                UPDATE trips SET available_seats = available_seats - ?
                WHERE id = ? AND status = 'SCHEDULED' AND departure_time > ? AND available_seats >= ?
                RETURNING price, departure_time
                """, (row, index) -> new SeatReservation(row.getBigDecimal(1), row.getObject(2, LocalDateTime.class)),
                quantity, tripId, now, quantity).stream().findFirst();
    }

    @Override
    public boolean hasOverlappingTrip(Long excludedId, Long vehicleId, LocalDateTime departure, LocalDateTime arrival) {
        return springDataTripRepository.hasOverlappingTrip(excludedId, excludedId != null, vehicleId, departure, arrival);
    }

    @Override
    public void advanceLifecycle(LocalDateTime now) {
        springDataTripRepository.advanceLifecycle(now);
    }

    @Override
    public boolean restoreSeats(Long tripId, int quantity) {
        return quantity > 0 && springDataTripRepository.updateAvailableSeats(tripId, quantity) == 1;
    }

    @Override
    public boolean vehicleHasAnyTrips(long vehicleId) {
        return springDataTripRepository.vehicleHasAnyTrips(vehicleId);
    }

    @Override
    public boolean vehicleHasOperationalTrips(long vehicleId) {
        return springDataTripRepository.vehicleHasOperationalTrips(vehicleId);
    }

    @Override
    public boolean routeHasAnyTrips(long routeId) {
        return springDataTripRepository.routeHasAnyTrips(routeId);
    }

    @Override
    public boolean routeHasOperationalTrips(long routeId) {
        return springDataTripRepository.routeHasOperationalTrips(routeId);
    }

    @Override
    public boolean anyOperationalTrips(Collection<Long> vehicleIds) {
        return !vehicleIds.isEmpty() && springDataTripRepository.anyOperationalTrips(vehicleIds);
    }
}
