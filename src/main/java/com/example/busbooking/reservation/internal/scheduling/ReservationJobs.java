package com.example.busbooking.reservation.internal.scheduling;

import com.example.busbooking.reservation.internal.booking.BookingService;
import com.example.busbooking.platform.api.JobMonitor;
import org.springframework.beans.factory.annotation.Value;
import com.example.busbooking.reservation.internal.trip.TripService;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Timers only: every decision is made by the Reservation use case it triggers. Each job is safe to run on every
 * instance at once (row locks with SKIP LOCKED, idempotent updates), so no leader election is needed.
 */
@Component
class ReservationJobs {
    private static final int MAX_EXPIRY_BATCHES_PER_RUN = 64;

    private final BookingService bookings;
    private final TripService trips;

    private final JobMonitor expiry;
    private volatile double lagSeconds;

    ReservationJobs(BookingService bookings, TripService trips, MeterRegistry registry,
                    @Value("${booking.hold-expiry-interval-ms:15000}") long intervalMs) {
        this.bookings = bookings;
        this.trips = trips;
        this.expiry = new JobMonitor(registry, "hold_expiry", intervalMs);
        Gauge.builder("booking.hold.expiry.lag", this, jobs -> jobs.lagSeconds)
                .baseUnit("seconds").register(registry);
    }

    @Scheduled(fixedDelay = 15_000)
    void sampleExpiryLag() {
        double lag = bookings.holdExpiryLagSeconds();
        if (lag > 60 && lagSeconds <= 60) {
            LoggerFactory.getLogger(ReservationJobs.class).warn("HOLD_EXPIRY_DELAYED lagSeconds={}", lag);
        }
        lagSeconds = lag;
    }

    @Scheduled(fixedDelayString = "${booking.hold-expiry-interval-ms:15000}")
    void expireHolds() {
        expiry.run(() -> {
            // Each call commits through the BookingService proxy before the next batch.
            for (int batch = 0; batch < MAX_EXPIRY_BATCHES_PER_RUN; batch++) {
                if (!bookings.expireHolds()) break;
            }
        });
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
