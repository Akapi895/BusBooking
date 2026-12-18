package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;
import com.example.busbooking.reservation.api.commands.TripCancellation;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.reservation.internal.inventory.SeatInventory.SeatState;
import com.example.busbooking.reservation.internal.booking.Booking;
import com.example.busbooking.reservation.internal.booking.BookingRepository;
import com.example.busbooking.reservation.internal.booking.BookingStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class BookingRepositoryAdapter implements BookingRepository {
    @PersistenceContext
    private EntityManager entityManager;

    private final SpringDataBookingRepository repository;
    private final BookingPersistenceMapper mapper;
    private final NamedParameterJdbcTemplate jdbc;

    public BookingRepositoryAdapter(SpringDataBookingRepository repository, BookingPersistenceMapper mapper,
                                    NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override
    public boolean hasInsufficientSeatsForNewHold(long tripId, int quantity, long userId, String key,
                                                  java.time.LocalDateTime now) {
        // An existing key takes precedence even on a sold-out trip.
        var params = new MapSqlParameterSource("trip", tripId).addValue("quantity", quantity)
                .addValue("user", userId).addValue("key", key).addValue("now", now);
        return jdbc.queryForObject("""
                SELECT set_config('lock_timeout', '200ms', true),
                       set_config('statement_timeout', '400ms', true),
                       EXISTS (SELECT 1 FROM trips
                               WHERE id = :trip AND status = 'SCHEDULED'
                                 AND departure_time > :now AND available_seats < :quantity)
                       AND NOT EXISTS (SELECT 1 FROM booking_idempotency
                                        WHERE user_id = :user AND request_key = :key) AS insufficient
                """, params, (row, index) -> row.getBoolean("insufficient"));
    }

    @Override
    public Optional<Booking> insertHold(Booking hold, int seatLimit, String reservedKey) {
        // Keep this statement AFTER the trip UPDATE: READ COMMITTED must see the previous
        // lock holder's committed bookings when checking the per-account limit.
        var params = new MapSqlParameterSource()
                .addValue("code", hold.getBookingCode()).addValue("userId", hold.getUserId())
                .addValue("tripId", hold.getTripId()).addValue("name", hold.getPassengerName())
                .addValue("phone", hold.getPassengerPhone()).addValue("quantity", hold.getQuantity())
                .addValue("price", hold.getUnitPrice()).addValue("total", hold.getTotalAmount())
                .addValue("booked", hold.getBookedAt()).addValue("expires", hold.getHoldExpiresAt())
                .addValue("notice", hold.getCancellationNoticeMinutes())
                .addValue("seatLimit", seatLimit).addValue("key", reservedKey);
        return jdbc.query("""
                WITH held AS (
                    INSERT INTO bookings (booking_code, user_id, trip_id, passenger_name, passenger_phone,
                                          quantity, unit_price, total_amount, status, booked_at, hold_expires_at,
                                          cancellation_notice_minutes)
                    SELECT :code, :userId, :tripId, :name, :phone, :quantity, :price, :total, 'HELD', :booked, :expires, :notice
                    WHERE :seatLimit <= 0 OR :quantity + (
                        SELECT COALESCE(sum(quantity), 0) FROM bookings
                        WHERE user_id = :userId AND trip_id = :tripId AND status IN ('HELD', 'CONFIRMED')
                    ) <= :seatLimit
                    RETURNING id
                ), linked AS (
                    UPDATE booking_idempotency SET booking_id = held.id FROM held
                    WHERE user_id = :userId AND request_key = :key AND booking_id IS NULL
                    RETURNING booking_id
                )
                SELECT id, EXISTS (SELECT 1 FROM linked) AS linked FROM held
                """, params, (row, index) -> {
            if (reservedKey != null && !row.getBoolean("linked")) {
                throw new IllegalStateException("Missing reserved booking key");
            }
            return hold.withId(row.getLong("id"));
        }).stream().findFirst();
    }

    public long countTakenSeats(Long tripId) {
        return repository.countSeats(tripId, List.of(BookingStatus.CONFIRMED, BookingStatus.HELD));
    }
    public Booking confirm(Long id) {
        return transition(id, "status = 'CONFIRMED', hold_expires_at = NULL",
                "status = 'HELD'", new MapSqlParameterSource());
    }
    public int cancelTripHolds(Long tripId) {
        return repository.cancelTripHolds(tripId);
    }
    public long expireHolds(java.time.LocalDateTime now, int tripLimit) {
        return repository.expireHolds(now, tripLimit);
    }
    public Optional<java.time.LocalDateTime> oldestHoldExpiry() {
        return repository.oldestHoldExpiry();
    }
    public List<Booking> findForAdmin(Long userId, Long tripId, BookingStatus status) {
        return findForAdmin(userId, tripId, status, Pageable.unpaged());
    }
    public List<Booking> findForAdmin(Long userId, Long tripId, BookingStatus status, int page, int size) {
        return findForAdmin(userId, tripId, status, PageRequest.of(page, size));
    }
    public long countForAdmin(Long userId, Long tripId, BookingStatus status) {
        return adminFilter(userId, tripId, status)
                .query(entityManager, "SELECT COUNT(b) FROM BookingEntity b", "", Long.class).getSingleResult();
    }
    private List<Booking> findForAdmin(Long userId, Long tripId, BookingStatus status, Pageable page) {
        var query = adminFilter(userId, tripId, status).query(entityManager, "SELECT b FROM BookingEntity b",
                " ORDER BY b.bookedAt DESC, b.id DESC", BookingEntity.class);
        if (page.isPaged()) query.setFirstResult(Math.toIntExact(page.getOffset())).setMaxResults(page.getPageSize());
        return query.getResultList().stream().map(mapper::toDomain).toList();
    }

    private AdminFilter adminFilter(Long userId, Long tripId, BookingStatus status) {
        var filter = new AdminFilter();
        if (userId != null) filter.add("b.userId = :userId", "userId", userId);
        if (tripId != null) filter.add("b.tripId = :tripId", "tripId", tripId);
        if (status != null) filter.add("b.status = :status", "status", status);
        return filter;
    }
    public Optional<Booking> findById(Long id) {
        return repository.findById(id).map(mapper::toDomain);
    }

    private static final String LOCK_FOR_CHANGE = """
                WITH locked_trip AS MATERIALIZED (
                    SELECT t.id, t.status AS trip_status, t.departure_time, t.available_seats, t.seat_capacity
                      FROM trips t JOIN bookings owner ON owner.trip_id = t.id
                     WHERE owner.id = :id AND (:admin OR owner.user_id = :user)
                       FOR %s OF t
                )
                SELECT b.id, b.booking_code, b.user_id, b.trip_id, b.passenger_name, b.passenger_phone,
                       b.quantity, b.unit_price, b.total_amount, b.status, b.booked_at, b.hold_expires_at,
                       b.cancellation_notice_minutes, t.trip_status, t.departure_time, t.available_seats, t.seat_capacity
                  FROM locked_trip t JOIN bookings b ON b.trip_id = t.id
                 WHERE b.id = :id AND (:admin OR b.user_id = :user)
                   FOR NO KEY UPDATE OF b
                """;
    // Confirmation reads trip state only. Shared row locks allow concurrent confirmations
    // while still conflicting with trip cancellation, departure and seat updates.
    private static final String LOCK_FOR_CONFIRM = LOCK_FOR_CHANGE.formatted("SHARE");
    private static final String LOCK_FOR_CANCEL = LOCK_FOR_CHANGE.formatted("NO KEY UPDATE");

    @Override
    public Optional<LockedBooking> lockForChange(Long bookingId, Long userId, boolean admin, Change change) {
        // Materialize only the trip lock and immutable identity first. READ COMMITTED can
        // recheck the booking row after waiting for a concurrent cancellation or expiry.
        var params = new MapSqlParameterSource("id", bookingId).addValue("user", userId).addValue("admin", admin);
        String sql = switch (change) {
            case CONFIRM -> LOCK_FOR_CONFIRM;
            case CANCEL -> LOCK_FOR_CANCEL;
        };
        return jdbc.query(sql, params, (row, index) -> new LockedBooking(readBooking(row), new SeatState(
                        TripStatus.valueOf(row.getString("trip_status")), row.getObject("departure_time", LocalDateTime.class),
                        row.getInt("available_seats"), row.getInt("seat_capacity")))).stream().findFirst();
    }

    public Optional<Booking> findByIdForUpdate(Long id) {
        return jdbc.query("""
                SELECT id, booking_code, user_id, trip_id, passenger_name, passenger_phone,
                       quantity, unit_price, total_amount, status, booked_at, hold_expires_at, cancellation_notice_minutes
                  FROM bookings WHERE id = :id FOR NO KEY UPDATE
                """, new MapSqlParameterSource("id", id), (row, index) -> readBooking(row)).stream().findFirst();
    }
    public List<Booking> findByUserId(Long userId) {
        return repository.findAllByUserIdOrderByBookedAtDescIdDesc(userId, Pageable.unpaged())
                .stream().map(mapper::toDomain).toList();
    }
    public List<Booking> findByUserId(Long userId, int page, int size) {
        return repository.findAllByUserIdOrderByBookedAtDescIdDesc(userId, PageRequest.of(page, size))
                .stream().map(mapper::toDomain).toList();
    }
    public Booking updateStatus(Long id, BookingStatus status) {
        if (status != BookingStatus.CANCELLED) throw new IllegalArgumentException("Expected cancellation");
        return transition(id, "status = 'CANCELLED', hold_expires_at = NULL",
                "status IN ('HELD', 'CONFIRMED')", new MapSqlParameterSource());
    }
    @Override
    public PageResult<Booking> historyPage(Long userId, BookingStatus status, PageQuery page) {
        // One PostgreSQL snapshot. Keep the count even if OFFSET is past the last row.
        var params = new MapSqlParameterSource("userId", userId)
                .addValue("limit", page.size()).addValue("offset", page.page() * page.size());
        String filter = "";
        if (status != null) {
            filter = " AND status = :status";
            params.addValue("status", status.name());
        }
        return jdbc.query("""
                WITH matching AS NOT MATERIALIZED (
                    SELECT id, booking_code, user_id, trip_id, passenger_name, passenger_phone, quantity,
                           unit_price, total_amount, status, booked_at, hold_expires_at, cancellation_notice_minutes
                      FROM bookings WHERE user_id = :userId%s
                )
                SELECT p.*, totals.total
                  FROM (SELECT count(*) AS total FROM matching) totals
                  LEFT JOIN (SELECT * FROM matching ORDER BY booked_at DESC, id DESC
                              LIMIT :limit OFFSET :offset) p ON true
                 ORDER BY p.booked_at DESC, p.id DESC
                """.formatted(filter), params, rows -> {
            var items = new ArrayList<Booking>(page.size());
            long total = 0;
            while (rows.next()) {
                total = rows.getLong("total");
                if (rows.getObject("id") != null) items.add(readBooking(rows));
            }
            return new PageResult<>(List.copyOf(items), page.page(), page.size(), total);
        });
    }

    public List<TripCancellation.RefundOwed> markTripRefundPending(Long tripId) {
        // Notice only bookings transitioned by this cancellation, in stable booking order.
        entityManager.flush();
        var refunds = jdbc.query("""
                WITH changed AS (
                    UPDATE bookings SET status = 'REFUND_PENDING'
                     WHERE trip_id = :tripId AND status = 'CONFIRMED'
                    RETURNING id, user_id, booking_code, passenger_name, total_amount
                )
                SELECT * FROM changed ORDER BY id
                """, new MapSqlParameterSource("tripId", tripId),
                (row, index) -> new TripCancellation.RefundOwed(row.getLong("id"), row.getLong("user_id"),
                        row.getString("booking_code"), row.getString("passenger_name"), row.getBigDecimal("total_amount")));
        entityManager.clear();
        return refunds;
    }
    public Booking markRefunded(Long id, java.time.Instant refundedAt) {
        return transition(id, "status = 'REFUNDED', refunded_at = :refundedAt",
                "status = 'REFUND_PENDING'", new MapSqlParameterSource("refundedAt", java.sql.Timestamp.from(refundedAt)));
    }

    // The service holds the row lock. Individual booking transitions use JDBC throughout.
    private Booking transition(Long id, String changes, String expected, MapSqlParameterSource params) {
        String sql = "UPDATE bookings SET " + changes + " WHERE id = :id AND " + expected + """
                 RETURNING id, booking_code, user_id, trip_id, passenger_name, passenger_phone,
                    quantity, unit_price, total_amount, status, booked_at, hold_expires_at, cancellation_notice_minutes
                """;
        return jdbc.queryForObject(sql, params.addValue("id", id), (row, index) -> readBooking(row));
    }

    private static Booking readBooking(ResultSet row) throws SQLException {
        return new Booking(row.getLong("id"), row.getString("booking_code"), row.getLong("user_id"),
                row.getLong("trip_id"), row.getString("passenger_name"), row.getString("passenger_phone"),
                row.getInt("quantity"), row.getBigDecimal("unit_price"), row.getBigDecimal("total_amount"),
                BookingStatus.valueOf(row.getString("status")), row.getObject("booked_at", LocalDateTime.class),
                row.getObject("hold_expires_at", LocalDateTime.class), row.getInt("cancellation_notice_minutes"));
    }
}
