package com.example.busbooking.reservation.internal.booking;

import com.example.busbooking.platform.api.RequestTiming;
import org.springframework.stereotype.Service;

/**
 * Entry point for a user's hold, confirm and cancel: admission control first, then the transactional use case.
 * Admission waits outside the transaction, so a request queued behind a busy trip holds no DB connection.
 */
@Service
public class BookingHolds {
    private final BookingAdmission admission;
    private final BookingService bookings;

    public BookingHolds(BookingAdmission admission, BookingService bookings) {
        this.admission = admission;
        this.bookings = bookings;
    }

    public Booking hold(Long userId, Long tripId, String passengerName, String passengerPhone, int quantity,
                        String idempotencyKey) {
        RequestTiming.phase("admission");
        try {
            return admission.run(tripId, userId, () -> {
                RequestTiming.phase("tx_open");
                return bookings.create(userId, tripId, passengerName, passengerPhone, quantity, idempotencyKey);
            });
        } finally {
            RequestTiming.phase("response");
        }
    }

    public Booking confirm(Long userId, boolean admin, Long bookingId) {
        return admission.runForUser(userId, () -> bookings.confirm(userId, admin, bookingId));
    }

    public Booking cancel(Long userId, boolean admin, Long bookingId) {
        return admission.runForUser(userId, () -> bookings.cancel(userId, admin, bookingId));
    }
}
