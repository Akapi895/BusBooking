package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.reservation.internal.inventory.SeatInventory;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;
import com.example.busbooking.reservation.internal.trip.Trip;
import com.example.busbooking.reservation.internal.trip.TripConflictException;
import com.example.busbooking.reservation.internal.trip.TripRepository;
import com.example.busbooking.platform.api.ConstraintViolations;
import jakarta.persistence.TypedQuery;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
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
    public PageResult<TripSnapshot> findForAdmin(Long routeId, TripStatus status, LocalDate departureDate, PageQuery page) {
        var filter = new AdminFilter();
        if (routeId != null) filter.add("t.routeId = :route", "route", routeId);
        if (status != null) filter.add("t.status = :status", "status", status);
        if (departureDate != null) {
            filter.add("t.departureTime >= :start", "start", departureDate.atStartOfDay());
            filter.add("t.departureTime < :end", "end", departureDate.plusDays(1).atStartOfDay());
        }
        var pageable = PageRequest.of(page.page(), page.size());
        var rows = filter.query(entityManager, SpringDataTripRepository.SNAPSHOT,
                        " ORDER BY t.departureTime, t.id", TripSnapshot.class)
                .setFirstResult(Math.toIntExact(pageable.getOffset())).setMaxResults(page.size()).getResultList();
        var result = org.springframework.data.support.PageableExecutionUtils.getPage(rows, pageable, () ->
                filter.query(entityManager, "SELECT COUNT(t) FROM TripEntity t", "", Long.class).getSingleResult());
        return new PageResult<>(rows, page.page(), page.size(), result.getTotalElements());
    }

    @Override
    public List<TripSnapshot> findSnapshotsByIdIn(Collection<Long> tripIds) {
        return tripIds.isEmpty() ? List.of() : springDataTripRepository.findSnapshotsByIdIn(tripIds);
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
    public PageResult<TripSnapshot> firstBookable(Collection<Long> routeIds, LocalDate date,
                                                  LocalDateTime now, int size) {
        if (routeIds != null && routeIds.isEmpty()) return new PageResult<>(List.of(), 0, size, 0);
        if (date != null && routeIds != null && routeIds.size() == 1) {
            return firstRouteDay(routeIds.iterator().next(), date, now, size);
        }
        var search = new BookableSearch(routeIds, date, now);
        // An uncorrelated scalar subquery lets PostgreSQL count once and use a separate ordered index scan.
        String from = " FROM TripEntity t" + search.filter;
        var rows = search.bind(entityManager.createQuery(SpringDataTripRepository.PROJECTION
                + ", (SELECT COUNT(t)" + from + ")" + from + " ORDER BY t.departureTime, t.id", Object[].class))
                .setMaxResults(size).getResultList();
        long total = rows.isEmpty() ? 0 : (Long) rows.getFirst()[1];
        return new PageResult<>(rows.stream().map(row -> (TripSnapshot) row[0]).toList(), 0, size, total);
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<TripSnapshot> searchBookable(Collection<Long> routeIds, LocalDate date,
                                                   LocalDateTime now, PageQuery page) {
        int number = page.page();
        int size = page.size();
        if (routeIds != null && routeIds.isEmpty()) return new PageResult<>(List.of(), number, size, 0);
        var search = new BookableSearch(routeIds, date, now);

        // REPEATABLE_READ fixes the count and the page to one snapshot. Skip from the
        // nearer end of the index, including when the last page is only partially full.
        long total = search.count();
        int offset = number * size;
        if (offset >= total) return new PageResult<>(List.of(), number, size, total);
        int length = (int) Math.min(size, total - offset);
        long fromEnd = total - offset - length;
        var items = fromEnd < offset ? search.fetch((int) fromEnd, length, true).reversed()
                : search.fetch(offset, length, false);
        return new PageResult<>(items, number, size, total);
    }

    private static final String SNAPSHOT_COLUMNS =
            "id, route_id, vehicle_id, departure_time, arrival_time, price, available_seats, status";

    // A route/day has a small index range. Read the exact total and page in one statement, without
    // a second index scan or a persistence context. Broad searches retain their separate count plan.
    private PageResult<TripSnapshot> firstRouteDay(long route, LocalDate date, LocalDateTime now, int size) {
        return jdbc.query("SELECT " + SNAPSHOT_COLUMNS + """
                , COUNT(*) OVER () AS total FROM trips
                WHERE route_id = ? AND status = 'SCHEDULED' AND available_seats > 0
                  AND departure_time > ? AND departure_time >= ? AND departure_time < ?
                ORDER BY departure_time, id LIMIT ?
                """, rows -> {
            var items = new ArrayList<TripSnapshot>();
            long total = 0;
            while (rows.next()) {
                total = rows.getLong("total");
                items.add(snapshot(rows));
            }
            return new PageResult<>(items, 0, size, total);
        }, route, now, date.atStartOfDay(), date.plusDays(1).atStartOfDay(), size);
    }

    @Override
    public Optional<TripSnapshot> findSnapshotById(Long tripId) {
        return jdbc.query("SELECT " + SNAPSHOT_COLUMNS + " FROM trips WHERE id = ?",
                (row, index) -> snapshot(row), tripId).stream().findFirst();
    }

    private static TripSnapshot snapshot(ResultSet row) throws SQLException {
        return new TripSnapshot(row.getLong("id"), row.getLong("route_id"), row.getLong("vehicle_id"),
                row.getObject("departure_time", LocalDateTime.class), row.getObject("arrival_time", LocalDateTime.class),
                row.getBigDecimal("price"), row.getInt("available_seats"), TripStatus.valueOf(row.getString("status")));
    }

    private final class BookableSearch {
        private final Collection<Long> routes;
        private final LocalDate date;
        private final LocalDateTime now;
        private final String filter;

        BookableSearch(Collection<Long> routes, LocalDate date, LocalDateTime now) {
            this.routes = routes;
            this.date = date;
            this.now = now;
            // Separate query plans for broad and selective searches. Only values are bound.
            filter = " WHERE t.departureTime > :now AND t.availableSeats > 0"
                    + " AND t.status = com.example.busbooking.reservation.api.read.TripStatus.SCHEDULED"
                    + (routes == null ? "" : " AND t.routeId IN :routeIds")
                    + (date == null ? "" : " AND t.departureTime >= :start AND t.departureTime < :end");
        }

        long count() {
            return bind(entityManager.createQuery("SELECT COUNT(t) FROM TripEntity t" + filter, Long.class))
                    .getSingleResult();
        }

        List<TripSnapshot> fetch(int offset, int limit, boolean backwards) {
            String order = backwards ? " ORDER BY t.departureTime DESC, t.id DESC" : " ORDER BY t.departureTime, t.id";
            return bind(entityManager.createQuery(SpringDataTripRepository.SNAPSHOT + filter + order, TripSnapshot.class))
                    .setFirstResult(offset).setMaxResults(limit).getResultList();
        }

        private <T> TypedQuery<T> bind(TypedQuery<T> query) {
            query.setParameter("now", now);
            if (routes != null) query.setParameter("routeIds", routes);
            if (date != null) {
                query.setParameter("start", date.atStartOfDay());
                query.setParameter("end", date.plusDays(1).atStartOfDay());
            }
            return query;
        }
    }

    @Override
    public Optional<Trip> findByIdForUpdate(Long tripId) {
        return springDataTripRepository.findByIdForUpdate(tripId)
                .map(tripPersistenceMapper::toDomain);
    }

    @Override
    public Optional<SeatState> readSeats(Long tripId) {
        return springDataTripRepository.findById(tripId).map(tripPersistenceMapper::toDomain).map(this::seatState);
    }

    @Override
    public Optional<SeatState> lockSeats(Long tripId) {
        return jdbc.query("""
                SELECT status, departure_time, available_seats, seat_capacity
                  FROM trips WHERE id = ? FOR NO KEY UPDATE
                """, (row, index) -> new SeatState(TripStatus.valueOf(row.getString("status")),
                row.getObject("departure_time", LocalDateTime.class), row.getInt("available_seats"),
                row.getInt("seat_capacity")), tripId).stream().findFirst();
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
        return quantity > 0 && jdbc.update("""
                UPDATE trips SET available_seats = available_seats + ?
                 WHERE id = ? AND available_seats + ? <= seat_capacity
                """, quantity, tripId, quantity) == 1;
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
