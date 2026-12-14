package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.reservation.api.commands.TripCancellation;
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
    public long expireHolds(java.time.LocalDateTime now) {
        return repository.expireHolds(now);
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
    public Optional<Ownership> findOwnership(Long id) {
        return repository.findOwnership(id).map(row -> new Ownership(row.getTripId(), row.getUserId()));
    }

    public Optional<Booking> findByIdForUpdate(Long id) {
        return repository.findByIdForUpdate(id).map(mapper::toDomain);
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
    public List<Booking> findByUserId(Long userId, BookingStatus status, int page, int size) {
        if (status == null) return findByUserId(userId, page, size);
        return repository.findAllByUserIdAndStatusOrderByBookedAtDescIdDesc(
                        userId, status, PageRequest.of(page, size)).stream()
                .map(mapper::toDomain).toList();
    }
    public long countByUserId(Long userId, BookingStatus status) {
        return status == null ? repository.countByUserId(userId)
                : repository.countByUserIdAndStatus(userId, status);
    }
    public List<TripCancellation.RefundOwed> markTripRefundPending(Long tripId) {
        repository.markTripRefundPending(tripId);
        return repository.findByTripIdAndStatusOrderById(tripId, BookingStatus.REFUND_PENDING).stream()
                .map(b -> new TripCancellation.RefundOwed(b.getId(), b.getUserId(), b.getBookingCode(),
                        b.getPassengerName(), b.getTotalAmount()))
                .toList();
    }
    public Booking markRefunded(Long id, java.time.Instant refundedAt) {
        return transition(id, "status = 'REFUNDED', refunded_at = :refundedAt",
                "status = 'REFUND_PENDING'", new MapSqlParameterSource("refundedAt", java.sql.Timestamp.from(refundedAt)));
    }

    // The service holds the row lock. Flush before JDBC and discard stale managed entities
    // just as the previous @Modifying(clearAutomatically = true) statements did.
    private Booking transition(Long id, String changes, String expected, MapSqlParameterSource params) {
        entityManager.flush();
        String sql = "UPDATE bookings SET " + changes + " WHERE id = :id AND " + expected + """
                 RETURNING id, booking_code, user_id, trip_id, passenger_name, passenger_phone,
                    quantity, unit_price, total_amount, status, booked_at, hold_expires_at, cancellation_notice_minutes
                """;
        Booking result = jdbc.queryForObject(sql, params.addValue("id", id), (row, index) ->
                new Booking(row.getLong("id"), row.getString("booking_code"), row.getLong("user_id"),
                        row.getLong("trip_id"), row.getString("passenger_name"), row.getString("passenger_phone"),
                        row.getInt("quantity"), row.getBigDecimal("unit_price"), row.getBigDecimal("total_amount"),
                        BookingStatus.valueOf(row.getString("status")), row.getObject("booked_at", java.time.LocalDateTime.class),
                        row.getObject("hold_expires_at", java.time.LocalDateTime.class), row.getInt("cancellation_notice_minutes")));
        entityManager.clear();
        return result;
    }
}
