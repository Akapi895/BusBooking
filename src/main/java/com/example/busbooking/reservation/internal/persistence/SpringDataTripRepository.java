
package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.reservation.api.read.TripSnapshot;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SpringDataTripRepository
        extends JpaRepository<TripEntity, Long> {

    String SNAPSHOT = """
        SELECT new com.example.busbooking.reservation.api.read.TripSnapshot(
            t.id, t.routeId, t.vehicleId, t.departureTime, t.arrivalTime, t.price, t.availableSeats, t.status)
        FROM TripEntity t
        """;

    @Query(SNAPSHOT + " WHERE t.id = :id")
    Optional<TripSnapshot> findSnapshotById(Long id);

    @Query(SNAPSHOT + " WHERE t.id IN :ids")
    List<TripSnapshot> findSnapshotsByIdIn(Collection<Long> ids);

    @Query(SNAPSHOT + """
        WHERE (:skipRoute = true OR t.routeId = :routeId)
          AND (:skipStatus = true OR t.status = :status)
          AND (:skipDate = true OR (t.departureTime >= :start AND t.departureTime < :end))
        ORDER BY t.departureTime ASC, t.id ASC
        """)
    Page<TripSnapshot> findForAdmin(Long routeId, com.example.busbooking.reservation.api.read.TripStatus status,
                                  LocalDateTime start, LocalDateTime end,
                                  boolean skipRoute, boolean skipStatus, boolean skipDate, Pageable pageable);

    @Query(SNAPSHOT + """
        WHERE (:allRoutes = true OR t.routeId IN :routeIds)
          AND (:skipDate = true OR t.departureTime >= :departureDate)
          AND (:skipDate = true OR t.departureTime < :departureDateEnd)
          AND t.departureTime > :now
          AND t.status = com.example.busbooking.reservation.api.read.TripStatus.SCHEDULED
          AND t.availableSeats > 0
        ORDER BY t.departureTime ASC, t.id ASC
        """)
    List<TripSnapshot> searchBookable(
            @Param("routeIds") Collection<Long> routeIds,
            @Param("allRoutes") boolean allRoutes,
            @Param("departureDate") LocalDateTime departureDate,
            @Param("departureDateEnd") LocalDateTime departureDateEnd,
            @Param("skipDate") boolean skipDate,
            @Param("now") LocalDateTime now,
            Pageable page
    );

    /** Same filter as {@link #searchBookable}; keep the two in step. */
    @Query("""
        SELECT COUNT(t)
        FROM TripEntity t
        WHERE (:allRoutes = true OR t.routeId IN :routeIds)
          AND (:skipDate = true OR t.departureTime >= :departureDate)
          AND (:skipDate = true OR t.departureTime < :departureDateEnd)
          AND t.departureTime > :now
          AND t.status = com.example.busbooking.reservation.api.read.TripStatus.SCHEDULED
          AND t.availableSeats > 0
        """)
    long countBookable(
            @Param("routeIds") Collection<Long> routeIds,
            @Param("allRoutes") boolean allRoutes,
            @Param("departureDate") LocalDateTime departureDate,
            @Param("departureDateEnd") LocalDateTime departureDateEnd,
            @Param("skipDate") boolean skipDate,
            @Param("now") LocalDateTime now
    );

    @Query("""
        SELECT CASE WHEN COUNT(t) > 0 THEN TRUE ELSE FALSE END FROM TripEntity t
        WHERE t.vehicleId = :vehicleId AND (:exclude = false OR t.id <> :excludedId)
          AND t.status <> com.example.busbooking.reservation.api.read.TripStatus.CANCELLED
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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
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
          AND t.availableSeats + :seatDelta BETWEEN 0 AND t.seatCapacity
        """)
    int updateAvailableSeats(
            @Param("tripId") Long tripId,
            @Param("seatDelta") int seatDelta
    );

    @Query(value = "SELECT EXISTS (SELECT 1 FROM trips WHERE vehicle_id = :vehicleId)", nativeQuery = true)
    boolean vehicleHasAnyTrips(@Param("vehicleId") Long vehicleId);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM trips
                WHERE vehicle_id = :vehicleId AND status IN ('SCHEDULED', 'IN_PROGRESS')
            )
            """, nativeQuery = true)
    boolean vehicleHasOperationalTrips(@Param("vehicleId") Long vehicleId);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM trips WHERE route_id = :routeId)", nativeQuery = true)
    boolean routeHasAnyTrips(@Param("routeId") Long routeId);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM trips
                WHERE route_id = :routeId AND status IN ('SCHEDULED', 'IN_PROGRESS')
            )
            """, nativeQuery = true)
    boolean routeHasOperationalTrips(@Param("routeId") Long routeId);

    @Query("""
        SELECT (count(t) > 0) FROM TripEntity t
        WHERE t.vehicleId IN :vehicleIds
          AND t.status IN (com.example.busbooking.reservation.api.read.TripStatus.SCHEDULED,
                           com.example.busbooking.reservation.api.read.TripStatus.IN_PROGRESS)
        """)
    boolean anyOperationalTrips(@Param("vehicleIds") Collection<Long> vehicleIds);
}
