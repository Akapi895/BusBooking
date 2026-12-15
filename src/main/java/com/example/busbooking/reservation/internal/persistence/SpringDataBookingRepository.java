package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.reservation.internal.booking.BookingStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface SpringDataBookingRepository extends JpaRepository<BookingEntity, Long> {
    @Query("SELECT COALESCE(SUM(b.quantity), 0) FROM BookingEntity b WHERE b.tripId = :tripId AND b.status IN :statuses")
    long countSeats(@Param("tripId") Long tripId, @Param("statuses") List<BookingStatus> statuses);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE bookings SET status = 'CANCELLED', hold_expires_at = NULL WHERE trip_id = :tripId AND status = 'HELD'",
            nativeQuery = true)
    int cancelTripHolds(@Param("tripId") Long tripId);

    // Claim trips before updating any bookings, just like confirmation and cancellation.
    // Not @Modifying: the statement ends in a SELECT, which executeUpdate would reject.
    @Query(value = """
        WITH locked_trips AS MATERIALIZED (
            SELECT t.id FROM trips t
             JOIN (
                 SELECT trip_id, min(hold_expires_at) AS oldest
                   FROM bookings WHERE status = 'HELD' AND hold_expires_at <= :now
                  GROUP BY trip_id
             ) due ON due.trip_id = t.id
             ORDER BY due.oldest, t.id
             LIMIT :limit FOR NO KEY UPDATE OF t SKIP LOCKED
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
        SELECT count(*) FROM locked_trips
        """, nativeQuery = true)
    long expireHolds(@Param("now") java.time.LocalDateTime now, @Param("limit") int tripLimit);

    @Query(value = "SELECT min(hold_expires_at) FROM bookings WHERE status = 'HELD'", nativeQuery = true)
    Optional<java.time.LocalDateTime> oldestHoldExpiry();

    List<BookingEntity> findAllByUserIdOrderByBookedAtDescIdDesc(Long userId, Pageable page);
}
