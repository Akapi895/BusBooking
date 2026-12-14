package com.example.busbooking.reservation.internal.booking;

import org.springframework.stereotype.Service;

/**
 * The single entry point for placing a hold: admission control first, then the transactional use case.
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
        return admission.run(tripId, () -> bookings.create(userId, tripId, passengerName, passengerPhone, quantity,
                idempotencyKey));
    }
}
