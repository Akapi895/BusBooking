package com.example.busbooking.reservation.internal.scheduling;

import com.example.busbooking.reservation.internal.booking.BookingService;
import com.example.busbooking.reservation.internal.trip.TripService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Timers only: every decision is made by the Reservation use case it triggers. Each job is safe to run on every
 * instance at once (row locks with SKIP LOCKED, idempotent updates), so no leader election is needed.
 */
@Component
class ReservationJobs {
    private final BookingService bookings;
    private final TripService trips;

    ReservationJobs(BookingService bookings, TripService trips) {
        this.bookings = bookings;
        this.trips = trips;
    }

    @Scheduled(fixedDelayString = "${booking.hold-expiry-interval-ms:15000}")
    void expireHolds() {
        bookings.expireHolds();
    }

    @Scheduled(fixedDelay = 60_000)
    void expireIdempotencyKeys() {
        bookings.expireIdempotencyKeys();
    }

    @Scheduled(fixedDelayString = "${booking.lifecycle.interval-ms:30000}")
    void advanceTripLifecycle() {
        trips.advanceTripLifecycle();
    }
}
