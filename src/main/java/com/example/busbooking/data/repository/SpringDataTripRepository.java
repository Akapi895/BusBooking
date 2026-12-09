
package com.example.busbooking.data.repository;

import com.example.busbooking.data.entity.TripEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SpringDataTripRepository
        extends JpaRepository<TripEntity, Long> {

    @Query("""
        SELECT t FROM TripEntity t
        JOIN FETCH t.route r
        JOIN FETCH r.origin
        JOIN FETCH r.destination
        JOIN FETCH t.vehicle v
        JOIN FETCH v.operator
        WHERE (:skipRoute = true OR t.routeId = :routeId)
          AND (:skipStatus = true OR t.status = :status)
          AND (:skipDate = true OR (t.departureTime >= :start AND t.departureTime < :end))
        ORDER BY t.departureTime ASC, t.id ASC
        """)
    List<TripEntity> findForAdmin(Long routeId, com.example.busbooking.domain.enums.TripStatus status,
                                  LocalDateTime start, LocalDateTime end,
                                  boolean skipRoute, boolean skipStatus, boolean skipDate);

    @Query("""
        SELECT t
        FROM TripEntity t
        JOIN FETCH t.route r
        JOIN FETCH r.origin
        JOIN FETCH r.destination
        JOIN FETCH t.vehicle v
        JOIN FETCH v.operator
        WHERE (:skipOrigin = true OR r.origin.id = :originId)
          AND (:skipDestination = true OR r.destination.id = :destinationId)
          AND (:skipDate = true OR t.departureTime >= :departureDate)
          AND (:skipDate = true OR t.departureTime < :departureDateEnd)
          AND t.departureTime > :now
          AND t.status = com.example.busbooking.domain.enums.TripStatus.SCHEDULED
          AND t.availableSeats > 0
        ORDER BY t.departureTime ASC, t.id ASC
        """)
    List<TripEntity> searchFiltered(
            @Param("originId") Long originId,
            @Param("destinationId") Long destinationId,
            @Param("departureDate") LocalDateTime departureDate,
            @Param("departureDateEnd") LocalDateTime departureDateEnd,
            @Param("skipOrigin") boolean skipOrigin,
            @Param("skipDestination") boolean skipDestination,
            @Param("skipDate") boolean skipDate,
            @Param("now") LocalDateTime now,
            Pageable page
    );

    @Query("""
        SELECT COUNT(t) FROM TripEntity t JOIN t.route r
        WHERE (:skipOrigin = true OR r.origin.id = :originId)
          AND (:skipDestination = true OR r.destination.id = :destinationId)
          AND (:skipDate = true OR t.departureTime >= :departureDate)
          AND (:skipDate = true OR t.departureTime < :departureDateEnd)
          AND t.departureTime > :now
          AND t.status = com.example.busbooking.domain.enums.TripStatus.SCHEDULED
          AND t.availableSeats > 0
        """)
    long countFiltered(Long originId, Long destinationId, LocalDateTime departureDate,
                       LocalDateTime departureDateEnd, boolean skipOrigin,
                       boolean skipDestination, boolean skipDate, LocalDateTime now);

    @Query("""
        SELECT CASE WHEN COUNT(t) > 0 THEN TRUE ELSE FALSE END FROM TripEntity t
        WHERE t.vehicleId = :vehicleId AND (:exclude = false OR t.id <> :excludedId)
          AND t.status <> com.example.busbooking.domain.enums.TripStatus.CANCELLED
          AND t.departureTime < :arrival AND t.arrivalTime > :departure
        """)
    boolean hasOverlappingTrip(Long excludedId, boolean exclude, Long vehicleId,
                               LocalDateTime departure, LocalDateTime arrival);

    @Modifying
    @Query(value = """
        UPDATE trips
           SET status = CASE WHEN arrival_time <= :now THEN 'COMPLETED' ELSE 'IN_PROGRESS' END
         WHERE (status = 'SCHEDULED' AND departure_time <= :now)
            OR (status = 'IN_PROGRESS' AND arrival_time <= :now)
        """, nativeQuery = true)
    int advanceLifecycle(LocalDateTime now);

    @Query("""
        SELECT t
        FROM TripEntity t
        JOIN FETCH t.route r
        JOIN FETCH r.origin
        JOIN FETCH r.destination
        JOIN FETCH t.vehicle v
        JOIN FETCH v.operator
        WHERE t.id = :tripId
        """)
    Optional<TripEntity> findDetailedById(
            @Param("tripId") Long tripId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    // Lock the root row before loading associations. A joined locking query can lose the row
    // during PostgreSQL's recheck if a concurrent update changes its vehicle foreign key.
    @Query("""
        SELECT t
        FROM TripEntity t
        WHERE t.id = :tripId
        """)
    Optional<TripEntity> findByIdForUpdate(
            @Param("tripId") Long tripId
    );

    @Modifying
    @Query("""
        UPDATE TripEntity t
        SET t.availableSeats = t.availableSeats + :seatDelta
        WHERE t.id = :tripId
          AND t.availableSeats + :seatDelta >= 0
        """)
    int updateAvailableSeats(
            @Param("tripId") Long tripId,
            @Param("seatDelta") int seatDelta
    );
}
