package com.example.busbooking.business.service;

import com.example.busbooking.business.port.repository.BookingRepository;
import com.example.busbooking.business.port.repository.BookingIdempotencyRepository;
import com.example.busbooking.business.port.repository.TripRepository;
import com.example.busbooking.domain.enums.BookingStatus;
import com.example.busbooking.domain.enums.TripStatus;
import com.example.busbooking.domain.exception.*;
import com.example.busbooking.domain.model.Booking;
import com.example.busbooking.domain.model.Trip;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class BookingService {
    private final BookingRepository bookingRepository;
    private final TripRepository tripRepository;
    private final BookingIdempotencyRepository idempotency;
    private final Clock clock;
    // Field injection keeps the default for services built directly in unit tests.
    @Value("${booking.hold-minutes:10}")
    private long holdMinutes = 10;
    @Value("${booking.max-seats-per-user-per-trip:10}")
    private int maxSeatsPerUserPerTrip = 10;

    public BookingService(BookingRepository bookingRepository, TripRepository tripRepository,
                          BookingIdempotencyRepository idempotency, Clock clock) {
        this.bookingRepository = bookingRepository;
        this.tripRepository = tripRepository;
        this.idempotency = idempotency;
        this.clock = clock;
    }

    @Transactional
    public Booking create(Long userId, Long tripId, String passengerName,
                          String passengerPhone, int quantity) {
        return create(userId, tripId, passengerName, passengerPhone, quantity, null);
    }

    @Transactional
    public Booking create(Long userId, Long tripId, String passengerName,
                          String passengerPhone, int quantity, String key) {
        if (quantity <= 0) throw new BusinessException("Quantity must be greater than zero");
        if (maxSeatsPerUserPerTrip > 0 && quantity > maxSeatsPerUserPerTrip) {
            throw new BusinessException("Maximum " + maxSeatsPerUserPerTrip + " seats per account for a single trip");
        }
        String name = AuthInputPolicy.fullName(passengerName);
        String phone = AuthInputPolicy.phone(passengerPhone);
        if (key != null) {
            if (!key.matches("[!-~]{1,128}")) {
                throw new InvalidAuthInputException("Idempotency-Key", "Use 1 to 128 visible ASCII characters");
            }
            String hash = hash(tripId, name, phone, quantity);
            var replay = idempotency.reserve(userId, key, hash, clock.instant());
            if (replay != null) {
                if (!hash.equals(replay.requestHash())) throw new IdempotencyConflictException();
                // Report the booking as it is now: it may have been cancelled or refunded since.
                return bookingRepository.findById(replay.bookingId()).orElseThrow();
            }
        }
        var reservation = tripRepository.reserveSeats(tripId, quantity, TravelTime.now(clock))
                .orElseGet(() -> reserveAfterRechecking(tripId, quantity));
        LocalDateTime now = TravelTime.now(clock);
        // The UPDATE can wait for another transaction across the departure boundary.
        if (!reservation.departureTime().isAfter(now)) {
            throw new BusinessException("Trip is not available for booking");
        }
        if (maxSeatsPerUserPerTrip > 0
                && bookingRepository.countUserTakenSeats(userId, tripId) + quantity > maxSeatsPerUserPerTrip) {
            throw new BusinessException("Maximum " + maxSeatsPerUserPerTrip + " seats per account for a single trip");
        }
        BigDecimal total = reservation.price().multiply(BigDecimal.valueOf(quantity));
        Booking booking = new Booking(null, "BK-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20), userId, tripId,
                name, phone, quantity, reservation.price(), total, BookingStatus.HELD, now, now.plusMinutes(holdMinutes));
        Booking saved = bookingRepository.save(booking);
        if (key != null) idempotency.complete(userId, key, saved.getId());
        return saved;
    }

    private TripRepository.SeatReservation reserveAfterRechecking(Long tripId, int quantity) {
        // Diagnose the miss against the locked row. A cancellation or admin change may already have made it bookable.
        Trip trip = tripRepository.findReservationForUpdate(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + tripId));
        LocalDateTime now = TravelTime.now(clock);
        if (trip.getStatus() != TripStatus.SCHEDULED || !trip.getDepartureTime().isAfter(now)) {
            throw new BusinessException("Trip is not available for booking");
        }
        if (trip.getAvailableSeats() < quantity) {
            throw new InsufficientSeatsException("Not enough available seats");
        }
        return tripRepository.reserveSeats(tripId, quantity, now)
                .orElseThrow(() -> new InsufficientSeatsException("Not enough available seats"));
    }

    @Transactional(readOnly = true)
    public Booking get(Long userId, boolean admin, Long bookingId) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with id: " + bookingId));
        verifyAccess(userId, admin, booking);
        return booking;
    }

    @Transactional(readOnly = true)
    public List<Booking> history(Long userId) {
        return bookingRepository.findByUserId(userId);
    }

    @Transactional(readOnly = true)
    public List<Booking> history(Long userId, int page, int size) {
        return bookingRepository.findByUserId(userId, page, size);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public com.example.busbooking.business.result.PageResult<Booking> historyPage(
            Long userId, BookingStatus status, int page, int size) {
        new com.example.busbooking.business.command.PageQuery(page, size);
        return new com.example.busbooking.business.result.PageResult<>(
                bookingRepository.findByUserId(userId, status, page, size), page, size,
                bookingRepository.countByUserId(userId, status));
    }

    @Transactional(readOnly = true)
    public List<Booking> listForAdmin(Long userId, Long tripId, BookingStatus status) {
        return bookingRepository.findForAdmin(userId, tripId, status);
    }

    @Transactional(readOnly = true)
    public List<Booking> listForAdmin(Long userId, Long tripId, BookingStatus status, int page, int size) {
        return bookingRepository.findForAdmin(userId, tripId, status, page, size);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public com.example.busbooking.business.result.PageResult<Booking> adminPage(
            Long userId, Long tripId, BookingStatus status, int page, int size) {
        new com.example.busbooking.business.command.PageQuery(page, size);
        if ((userId != null && userId <= 0) || (tripId != null && tripId <= 0)) {
            throw new BusinessException("User and trip IDs must be positive");
        }
        return new com.example.busbooking.business.result.PageResult<>(
                bookingRepository.findForAdmin(userId, tripId, status, page, size), page, size,
                bookingRepository.countForAdmin(userId, tripId, status));
    }

    @Transactional
    public Booking confirm(Long userId, boolean admin, Long bookingId) {
        // Locking the booking makes a concurrent hold expiry or trip cancellation wait for this decision.
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with id: " + bookingId));
        verifyAccess(userId, admin, booking);
        if (booking.getStatus() == BookingStatus.CONFIRMED) return booking;
        if (booking.getStatus() == BookingStatus.EXPIRED) throw new HoldExpiredException();
        if (booking.getStatus() != BookingStatus.HELD) {
            throw new BusinessException("Only held bookings can be confirmed");
        }
        LocalDateTime now = TravelTime.now(clock);
        // The expiry job runs every few seconds; a lapsed hold is refused even before it runs.
        if (!now.isBefore(booking.getHoldExpiresAt())) throw new HoldExpiredException();
        Trip trip = tripRepository.findById(booking.getTripId())
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + booking.getTripId()));
        if (trip.getStatus() != TripStatus.SCHEDULED || !trip.getDepartureTime().isAfter(now)) {
            throw new BusinessException("Trip is not available for booking");
        }
        return bookingRepository.confirm(bookingId);
    }

    @Transactional
    public Booking cancel(Long userId, boolean admin, Long bookingId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with id: " + bookingId));
        verifyAccess(userId, admin, booking);
        if (booking.getStatus() == BookingStatus.CANCELLED) {
            return booking;
        }
        if (booking.getStatus() == BookingStatus.EXPIRED) {
            throw new BusinessException("The seat hold has expired; nothing to cancel");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED && booking.getStatus() != BookingStatus.HELD) {
            throw new BusinessException("The trip was cancelled; this booking is being refunded");
        }
        Trip trip = tripRepository.findByIdForUpdate(booking.getTripId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Trip not found with id: " + booking.getTripId()));
        if (!admin && !TravelTime.now(clock).isBefore(trip.getDepartureTime().minusMinutes(30))) {
            throw new BusinessException("The cancellation window has closed");
        }
        // Admins skip the 30-minute window, but a departed trip's seats can no longer be restored.
        if (trip.getStatus() != TripStatus.SCHEDULED || !TravelTime.now(clock).isBefore(trip.getDepartureTime())) {
            throw new BusinessException("Bookings can only be cancelled before the trip departs");
        }
        if (trip.getVehicle() == null
                || (long) trip.getAvailableSeats() + booking.getQuantity() > trip.getVehicle().seatCapacity()) {
            throw new BusinessException("Unable to restore available seats");
        }
        if (!tripRepository.updateAvailableSeats(booking.getTripId(), booking.getQuantity())) {
            throw new BusinessException("Unable to restore available seats");
        }
        return bookingRepository.updateStatus(bookingId, BookingStatus.CANCELLED);
    }

    /** Records that an admin has paid back a booking of a cancelled trip outside the system. */
    @Transactional
    public Booking markRefunded(Long bookingId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with id: " + bookingId));
        if (booking.getStatus() != BookingStatus.REFUND_PENDING) {
            throw new BusinessException("Only bookings awaiting a refund can be marked refunded");
        }
        return bookingRepository.markRefunded(bookingId, clock.instant());
    }

    private void verifyAccess(Long userId, boolean admin, Booking booking) {
        if (!admin && !booking.getUserId().equals(userId)) {
            throw new ForbiddenOperationException("You do not have access to this booking");
        }
    }

    private String hash(Long tripId, String name, String phone, int quantity) {
        String request = tripId + "\n" + name + "\n" + phone + "\n" + quantity;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(request.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Returns the seats of lapsed holds; safe to run on every instance at once. */
    @Scheduled(fixedDelayString = "${booking.hold-expiry-interval-ms:15000}")
    @Transactional
    public void expireHolds() {
        bookingRepository.expireHolds(TravelTime.now(clock));
    }

    @Scheduled(fixedDelay = 60_000)
    public void expireIdempotencyKeys() {
        idempotency.deleteExpired(clock.instant());
    }
}
