package com.example.busbooking.reservation.internal.booking;

import com.example.busbooking.platform.api.RequestTiming;
import com.example.busbooking.platform.api.BusinessException;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import com.example.busbooking.platform.api.TravelTime;
import com.example.busbooking.reservation.internal.inventory.SeatInventory.SeatState;
import com.example.busbooking.reservation.internal.inventory.SeatInventory;
import com.example.busbooking.reservation.api.read.TripStatus;
import org.springframework.beans.factory.annotation.Value;
import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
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
    private final SeatInventory inventory;
    private final BookingIdempotencyRepository idempotency;
    private final Clock clock;
    private final AuditRecorder audit;
    // Field injection keeps the default for services built directly in unit tests.
    @Value("${booking.hold-minutes:10}")
    private long holdMinutes = 10;
    @Value("${booking.max-seats-per-user-per-trip:10}")
    private int maxSeatsPerUserPerTrip = 10;

    private int cancellationNoticeMinutes = 30;

    @Value("${booking.cancellation-notice-minutes:30}")
    void setCancellationNoticeMinutes(int minutes) {
        if (minutes < 0) throw new IllegalArgumentException("Cancellation notice must be non-negative");
        cancellationNoticeMinutes = minutes;
    }

    public BookingService(BookingRepository bookingRepository, SeatInventory inventory,
                          BookingIdempotencyRepository idempotency, Clock clock, AuditRecorder audit) {
        this.bookingRepository = bookingRepository;
        this.inventory = inventory;
        this.idempotency = idempotency;
        this.clock = clock;
        this.audit = audit;
    }

    /** Prime validation and the read-only precheck without creating keys, holds or audit events. */
    @Transactional(readOnly = true)
    public void warmUpHold(String name, String phone) {
        hash(0L, PassengerDetailsPolicy.fullName(name), PassengerDetailsPolicy.phone(phone), 1);
        bookingRepository.hasInsufficientSeatsForNewHold(0L, 1, 0L, "warmup", TravelTime.now(clock));
    }

    @Transactional(timeout = 1)
    public Booking create(Long userId, Long tripId, String passengerName,
                          String passengerPhone, int quantity) {
        return create(userId, tripId, passengerName, passengerPhone, quantity, null);
    }

    @Transactional(timeout = 1)
    public Booking create(Long userId, Long tripId, String passengerName,
                          String passengerPhone, int quantity, String key) {
        RequestTiming.phase("validate");
        if (quantity <= 0) throw new BusinessException("Quantity must be greater than zero");
        if (maxSeatsPerUserPerTrip > 0 && quantity > maxSeatsPerUserPerTrip) {
            throw new BusinessException("Maximum " + maxSeatsPerUserPerTrip + " seats per account for a single trip");
        }
        String name = PassengerDetailsPolicy.fullName(passengerName);
        String phone = PassengerDetailsPolicy.phone(passengerPhone);
        if (key != null) PassengerDetailsPolicy.idempotencyKey(key);
        RequestTiming.phase("precheck");
        if (bookingRepository.hasInsufficientSeatsForNewHold(tripId, quantity, userId, key,
                TravelTime.now(clock))) {
            throw new InsufficientSeatsException("Not enough available seats");
        }
        if (key != null) {
            RequestTiming.phase("idempotency");
            String hash = hash(tripId, name, phone, quantity);
            var replay = idempotency.reserve(userId, key, hash, clock.instant());
            if (replay != null) {
                if (!hash.equals(replay.requestHash())) throw new IdempotencyConflictException();
                // Report the booking as it is now: it may have been cancelled or refunded since.
                return bookingRepository.findById(replay.bookingId()).orElseThrow();
            }
        }
        RequestTiming.phase("inventory");
        String code = "BK-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        var reservation = inventory.reserveSeats(tripId, quantity, TravelTime.now(clock))
                .orElseGet(() -> reserveAfterRechecking(tripId, quantity));
        LocalDateTime now = TravelTime.now(clock);
        // The UPDATE can wait for another transaction across the departure boundary.
        if (!reservation.departureTime().isAfter(now)) {
            throw new BusinessException("Trip is not available for booking");
        }
        RequestTiming.phase("insert");
        BigDecimal total = reservation.price().multiply(BigDecimal.valueOf(quantity));
        Booking booking = new Booking(null, code, userId, tripId,
                name, phone, quantity, reservation.price(), total, BookingStatus.HELD, now, now.plusMinutes(holdMinutes),
                cancellationNoticeMinutes);
        var held = bookingRepository.insertHold(booking, maxSeatsPerUserPerTrip, key)
                .orElseThrow(() -> new BusinessException(
                        "Maximum " + maxSeatsPerUserPerTrip + " seats per account for a single trip"));
        RequestTiming.phase("commit");
        return held;
    }

    private SeatInventory.SeatReservation reserveAfterRechecking(Long tripId, int quantity) {
        // A sold-out burst must not lock the trip just to report a miss. If seats reappear,
        // only the conditional UPDATE below can reserve them, including a fresh departure check.
        SeatState trip = inventory.readSeats(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + tripId));
        LocalDateTime now = TravelTime.now(clock);
        if (trip.status() != TripStatus.SCHEDULED || !trip.departureTime().isAfter(now)) {
            throw new BusinessException("Trip is not available for booking");
        }
        if (trip.availableSeats() < quantity) {
            throw new InsufficientSeatsException("Not enough available seats");
        }
        return inventory.reserveSeats(tripId, quantity, now)
                .orElseThrow(() -> new InsufficientSeatsException("Not enough available seats"));
    }

    @Transactional(readOnly = true)
    public Booking get(Long userId, boolean admin, Long bookingId) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with id: " + bookingId));
        verifyAccess(userId, admin, booking.getUserId(), bookingId);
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

    public PageResult<Booking> historyPage(
            Long userId, BookingStatus status, int page, int size) {
        return bookingRepository.historyPage(userId, status, new PageQuery(page, size));
    }

    @Transactional(readOnly = true)
    public List<Booking> listForAdmin(Long userId, Long tripId, BookingStatus status) {
        return bookingRepository.findForAdmin(userId, tripId, status);
    }

    @Transactional(readOnly = true)
    public List<Booking> listForAdmin(Long userId, Long tripId, BookingStatus status, int page, int size) {
        return bookingRepository.findForAdmin(userId, tripId, status, page, size);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PageResult<Booking> adminPage(
            Long userId, Long tripId, BookingStatus status, int page, int size) {
        new PageQuery(page, size);
        if ((userId != null && userId <= 0) || (tripId != null && tripId <= 0)) {
            throw new BusinessException("User and trip IDs must be positive");
        }
        return new PageResult<>(
                bookingRepository.findForAdmin(userId, tripId, status, page, size), page, size,
                bookingRepository.countForAdmin(userId, tripId, status));
    }

    @Transactional
    public Booking confirm(Long userId, boolean admin, Long bookingId) {
        SeatState trip = lockTripForBooking(userId, admin, bookingId);
        Booking booking = lockedBooking(bookingId);
        if (booking.getStatus() == BookingStatus.CONFIRMED) return booking;
        if (booking.getStatus() == BookingStatus.EXPIRED) throw new HoldExpiredException();
        if (booking.getStatus() != BookingStatus.HELD) {
            throw new BusinessException("Only held bookings can be confirmed");
        }
        LocalDateTime now = TravelTime.now(clock);
        // The expiry job runs every few seconds; a lapsed hold is refused even before it runs.
        if (!now.isBefore(booking.getHoldExpiresAt())) throw new HoldExpiredException();
        if (trip.status() != TripStatus.SCHEDULED || !trip.departureTime().isAfter(now)) {
            throw new BusinessException("Trip is not available for booking");
        }
        Booking confirmed = bookingRepository.confirm(bookingId);
        var event = AuditEvent.succeeded("booking.confirmed", "booking", bookingId)
                .with("trip_id", booking.getTripId()).with("seats", booking.getQuantity());
        // An admin confirming someone else's hold is the case worth singling out.
        audit.record(admin && !booking.getUserId().equals(userId) ? event.with("on_behalf", true) : event);
        return confirmed;
    }

    @Transactional
    public Booking cancel(Long userId, boolean admin, Long bookingId) {
        SeatState trip = lockTripForBooking(userId, admin, bookingId);
        Booking booking = lockedBooking(bookingId);
        if (booking.getStatus() == BookingStatus.CANCELLED) {
            return booking;
        }
        if (booking.getStatus() == BookingStatus.EXPIRED) {
            throw new BusinessException("The seat hold has expired; nothing to cancel");
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED && booking.getStatus() != BookingStatus.HELD) {
            throw new BusinessException("The trip was cancelled; this booking is being refunded");
        }
        LocalDateTime now = TravelTime.now(clock);
        if (!admin && !now.isBefore(trip.departureTime().minusMinutes(booking.getCancellationNoticeMinutes()))) {
            throw new BusinessException("The cancellation window has closed");
        }
        // Admins skip the ticket's notice period, but a departed trip's seats can no longer be restored.
        if (trip.status() != TripStatus.SCHEDULED || !now.isBefore(trip.departureTime())) {
            throw new BusinessException("Bookings can only be cancelled before the trip departs");
        }
        if ((long) trip.availableSeats() + booking.getQuantity() > trip.seatCapacity()) {
            throw new BusinessException("Unable to restore available seats");
        }
        if (!inventory.restoreSeats(booking.getTripId(), booking.getQuantity())) {
            throw new BusinessException("Unable to restore available seats");
        }
        Booking cancelled = bookingRepository.updateStatus(bookingId, BookingStatus.CANCELLED);
        audit.record(AuditEvent.succeeded(admin ? "booking.cancelled_by_admin" : "booking.cancelled", "booking",
                bookingId).with("trip_id", booking.getTripId()).with("seats", booking.getQuantity()));
        return cancelled;
    }

    /** Records that an admin has paid back a booking of a cancelled trip outside the system. */
    @Transactional
    public Booking markRefunded(Long bookingId) {
        Booking booking = lockedBooking(bookingId);
        if (booking.getStatus() != BookingStatus.REFUND_PENDING) {
            throw new BusinessException("Only bookings awaiting a refund can be marked refunded");
        }
        Booking refunded = bookingRepository.markRefunded(bookingId, clock.instant());
        audit.record(AuditEvent.succeeded("booking.refunded", "booking", bookingId)
                .with("amount", booking.getTotalAmount().toPlainString()));
        return refunded;
    }

    private SeatState lockTripForBooking(Long userId, boolean admin, Long bookingId) {
        // Read immutable IDs without loading a Booking entity into the persistence context.
        var owner = bookingRepository.findOwnership(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with id: " + bookingId));
        verifyAccess(userId, admin, owner.userId(), bookingId);
        return inventory.lockSeats(owner.tripId())
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + owner.tripId()));
    }

    private Booking lockedBooking(Long bookingId) {
        return bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found with id: " + bookingId));
    }

    /** Someone else's booking looks the same as a missing one, so booking IDs cannot be probed. */
    private void verifyAccess(Long userId, boolean admin, Long ownerId, Long bookingId) {
        if (!admin && !ownerId.equals(userId)) {
            throw new ResourceNotFoundException("Booking not found with id: " + bookingId);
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

    /** Releases lapsed holds in one transaction. A full batch warrants another pass. */
    @Transactional
    public boolean expireHolds() {
        int tripLimit = 128;
        return bookingRepository.expireHolds(TravelTime.now(clock), tripLimit) == tripLimit;
    }

    public double holdExpiryLagSeconds() {
        return bookingRepository.oldestHoldExpiry()
                .map(expiry -> Math.max(0, java.time.Duration.between(expiry, TravelTime.now(clock)).toMillis() / 1000.0))
                .orElse(0.0);
    }

    public void expireIdempotencyKeys() {
        idempotency.deleteExpired(clock.instant());
    }
}
