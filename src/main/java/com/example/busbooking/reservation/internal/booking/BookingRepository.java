package com.example.busbooking.reservation.internal.booking;

import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;
import com.example.busbooking.reservation.internal.inventory.SeatCommitments;

import java.util.List;
import java.util.Optional;

public interface BookingRepository extends SeatCommitments {
    /** Applies transaction-local DB timeouts and checks for a shortage without blocking potential replays. */
    boolean hasInsufficientSeatsForNewHold(long tripId, int quantity, long userId, String key,
                                           java.time.LocalDateTime now);

    record Ownership(Long tripId, Long userId) { }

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
    PageResult<Booking> historyPage(Long userId, BookingStatus status, PageQuery page);
    Booking updateStatus(Long bookingId, BookingStatus status);
    Booking markRefunded(Long bookingId, java.time.Instant refundedAt);
    Booking confirm(Long bookingId);
    /** Expires holds and restores seats atomically. Returns the number of trips locked in this batch. */
    long expireHolds(java.time.LocalDateTime now, int tripLimit);
    Optional<java.time.LocalDateTime> oldestHoldExpiry();
}
