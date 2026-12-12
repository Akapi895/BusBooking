package com.example.busbooking.core.internal.booking;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Per instance. The supplier opens the transaction only after admission. */
@Component
public class BookingAdmission {
    private static final class TripGate {
        final Semaphore permits;
        int users; // Running and waiting callers, changed only inside compute for this trip.

        TripGate(int limit) {
            this.permits = new Semaphore(limit, true);
        }
    }

    private final ConcurrentHashMap<Long, TripGate> gates = new ConcurrentHashMap<>();
    private final int limit;
    private final Semaphore total;
    private final Semaphore waiting;
    private final long waitMs;

    public BookingAdmission(@Value("${booking.max-in-flight-per-trip:8}") int limit,
                            @Value("${booking.max-in-flight-total:8}") int totalLimit,
                            @Value("${booking.max-waiting:32}") int maxWaiting,
                            @Value("${booking.admission-wait-ms:0}") long waitMs) {
        if (limit < 1) throw new IllegalArgumentException("booking.max-in-flight-per-trip must be positive");
        if (totalLimit < 1) throw new IllegalArgumentException("booking.max-in-flight-total must be positive");
        if (maxWaiting < 0 || waitMs < 0) throw new IllegalArgumentException("Negative booking queue limit");
        this.limit = limit;
        this.total = new Semaphore(totalLimit);
        this.waiting = new Semaphore(maxWaiting);
        this.waitMs = waitMs;
    }

    public <T> T run(long tripId, Supplier<T> booking) {
        TripGate gate = gates.compute(tripId, (id, current) -> {
            if (current == null) current = new TripGate(limit);
            current.users++;
            return current;
        });
        boolean admitted = false;
        try {
            admitted = acquire(gate.permits);
            if (!admitted || !total.tryAcquire()) throw new BookingBusyException();
            try {
                return booking.get();
            } finally {
                total.release();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new BookingBusyException();
        } finally {
            if (admitted) gate.permits.release();
            gates.compute(tripId, (id, current) -> --current.users == 0 ? null : current);
        }
    }

    private boolean acquire(Semaphore trip) throws InterruptedException {
        // Timed tryAcquire honors FIFO even at zero. Waiters never consume the global DB budget.
        if (trip.tryAcquire(0, TimeUnit.MILLISECONDS)) return true;
        if (waitMs == 0 || !waiting.tryAcquire()) return false;
        try {
            return trip.tryAcquire(waitMs, TimeUnit.MILLISECONDS);
        } finally {
            waiting.release();
        }
    }
}
