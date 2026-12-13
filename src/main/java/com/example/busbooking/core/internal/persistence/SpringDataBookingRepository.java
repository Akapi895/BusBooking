package com.example.busbooking.core.internal.persistence;

import com.example.busbooking.core.internal.booking.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface SpringDataBookingRepository extends JpaRepository<BookingEntity, Long> {
    @Query("SELECT COALESCE(SUM(b.quantity), 0) FROM BookingEntity b WHERE b.tripId = :tripId AND b.status IN :statuses")
    long countSeats(@Param("tripId") Long tripId, @Param("statuses") List<BookingStatus> statuses);

    @Query("SELECT COALESCE(SUM(b.quantity), 0) FROM BookingEntity b WHERE b.userId = :userId AND b.tripId = :tripId AND b.status IN :statuses")
    long countUserSeats(@Param("userId") Long userId, @Param("tripId") Long tripId, @Param("statuses") List<BookingStatus> statuses);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE bookings SET status = 'CONFIRMED', hold_expires_at = NULL WHERE id = :id AND status = 'HELD'",
            nativeQuery = true)
    int confirm(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE bookings SET status = 'CANCELLED', hold_expires_at = NULL WHERE trip_id = :tripId AND status = 'HELD'",
            nativeQuery = true)
    int cancelTripHolds(@Param("tripId") Long tripId);

    // Claim trips before updating any bookings, just like confirmation and cancellation.
    // Not @Modifying: the statement ends in a SELECT, which executeUpdate would reject.
    @Query(value = """
        WITH locked_trips AS MATERIALIZED (
            SELECT t.id FROM trips t
             WHERE t.id IN (
                 SELECT trip_id FROM bookings WHERE status = 'HELD' AND hold_expires_at <= :now
             )
             ORDER BY t.id FOR NO KEY UPDATE SKIP LOCKED
        ), lapsed AS (
            UPDATE bookings SET status = 'EXPIRED', hold_expires_at = NULL
             WHERE status = 'HELD' AND hold_expires_at <= :now
               AND trip_id IN (SELECT id FROM locked_trips)
            RETURNING trip_id, quantity
        ), seats AS (
            SELECT trip_id, sum(quantity) AS quantity FROM lapsed GROUP BY trip_id
        ), restored AS (
            UPDATE trips t SET available_seats = t.available_seats + s.quantity
              FROM seats s WHERE t.id = s.trip_id
            RETURNING t.id
        )
        SELECT count(*) FROM lapsed
        """, nativeQuery = true)
    long expireHolds(@Param("now") java.time.LocalDateTime now);

    @Query("""
        SELECT b FROM BookingEntity b
        WHERE (:skipUser = true OR b.userId = :userId)
          AND (:skipTrip = true OR b.tripId = :tripId)
          AND (:skipStatus = true OR b.status = :status)
        ORDER BY b.bookedAt DESC, b.id DESC
        """)
    List<BookingEntity> findForAdmin(Long userId, Long tripId, BookingStatus status,
                                     boolean skipUser, boolean skipTrip, boolean skipStatus, Pageable page);
    @Query("""
        SELECT count(b) FROM BookingEntity b
        WHERE (:skipUser = true OR b.userId = :userId)
          AND (:skipTrip = true OR b.tripId = :tripId)
          AND (:skipStatus = true OR b.status = :status)
        """)
    long countForAdmin(Long userId, Long tripId, BookingStatus status,
                       boolean skipUser, boolean skipTrip, boolean skipStatus);
    List<BookingEntity> findAllByUserIdOrderByBookedAtDescIdDesc(Long userId, Pageable page);
    List<BookingEntity> findAllByUserIdAndStatusOrderByBookedAtDescIdDesc(
            Long userId, BookingStatus status, Pageable page);
    long countByUserId(Long userId);
    long countByUserIdAndStatus(Long userId, BookingStatus status);

    interface BookingOwnership {
        Long getTripId();
        Long getUserId();
    }

    @Query("SELECT b.tripId AS tripId, b.userId AS userId FROM BookingEntity b WHERE b.id = :id")
    Optional<BookingOwnership> findOwnership(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM BookingEntity b WHERE b.id = :id")
    Optional<BookingEntity> findByIdForUpdate(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE BookingEntity b SET b.status = :status, b.holdExpiresAt = NULL WHERE b.id = :id")
    int updateStatus(@Param("id") Long id, @Param("status") BookingStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
        UPDATE bookings SET status = 'REFUND_PENDING'
         WHERE trip_id = :tripId AND status = 'CONFIRMED'
        """, nativeQuery = true)
    int markTripRefundPending(@Param("tripId") Long tripId);

    List<BookingEntity> findByTripIdAndStatusOrderById(Long tripId, BookingStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
        UPDATE bookings SET status = 'REFUNDED', refunded_at = :at
         WHERE id = :id AND status = 'REFUND_PENDING'
        """, nativeQuery = true)
    int markRefunded(@Param("id") Long id, @Param("at") java.time.Instant at);
}
