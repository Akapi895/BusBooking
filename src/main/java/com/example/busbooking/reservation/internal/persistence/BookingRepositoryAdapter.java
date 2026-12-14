package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.reservation.api.commands.TripCancellation;
import com.example.busbooking.reservation.internal.booking.Booking;
import com.example.busbooking.reservation.internal.booking.BookingRepository;
import com.example.busbooking.reservation.internal.booking.BookingStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import java.util.List;
import java.util.Optional;

@Component
public class BookingRepositoryAdapter implements BookingRepository {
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
        repository.confirm(id);
        return repository.findById(id).map(mapper::toDomain).orElseThrow();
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
        return repository.countForAdmin(userId, tripId, status, userId == null, tripId == null, status == null);
    }
    private List<Booking> findForAdmin(Long userId, Long tripId, BookingStatus status, Pageable page) {
        return repository.findForAdmin(userId, tripId, status, userId == null, tripId == null, status == null, page)
                .stream().map(mapper::toDomain).toList();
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
        repository.updateStatus(id, status);
        return repository.findById(id).map(mapper::toDomain).orElseThrow();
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
        repository.markRefunded(id, refundedAt);
        return repository.findById(id).map(mapper::toDomain).orElseThrow();
    }
}
