package com.example.busbooking.core.internal.booking;

import java.util.List;
import java.util.Optional;

public interface BookingRepository {
    record Ownership(Long tripId, Long userId) { }

    /** Seats a trip has given out: confirmed bookings plus holds the expiry job has not released yet. */
    long countTakenSeats(Long tripId);
    List<Booking> findForAdmin(Long userId, Long tripId, BookingStatus status);
    List<Booking> findForAdmin(Long userId, Long tripId, BookingStatus status,
                               int page, int size);
    long countForAdmin(Long userId, Long tripId, BookingStatus status);
    /** Called after reserving seats on the trip. Empty when the account quota would be exceeded. */
    Optional<Booking> insertHold(Booking hold, int seatLimit, String reservedKey);
    Optional<Booking> findById(Long bookingId);
    Optional<Ownership> findOwnership(Long bookingId);
    Optional<Booking> findByIdForUpdate(Long bookingId);
    List<Booking> findByUserId(Long userId);
    List<Booking> findByUserId(Long userId, int page, int size);
    List<Booking> findByUserId(Long userId, BookingStatus status, int page, int size);
    long countByUserId(Long userId, BookingStatus status);
    Booking updateStatus(Long bookingId, BookingStatus status);
    /** Moves every confirmed booking of the trip to REFUND_PENDING and returns the refunds now owed. */
    List<com.example.busbooking.core.api.commands.TripCancellation.RefundOwed> markTripRefundPending(Long tripId);
    Booking markRefunded(Long bookingId, java.time.Instant refundedAt);
    Booking confirm(Long bookingId);
    /** Cancels every HELD booking of the trip; the caller restores their seats. */
    int cancelTripHolds(Long tripId);
    /** Moves lapsed holds to EXPIRED and returns their seats to the trips, in one statement. */
    long expireHolds(java.time.LocalDateTime now);
}
