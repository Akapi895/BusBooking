package com.example.busbooking.reservation.internal.booking;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;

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
    private final ConcurrentHashMap<Long, Integer> userCalls = new ConcurrentHashMap<>();
    private final int limit;
    private final int userLimit;
    private final Semaphore total;
    private final Semaphore waiting;
    private final Semaphore tripWaiting;
    private final Semaphore contested;
    private final long waitMs;
    private final long globalWaitMs;
    private final MeterRegistry metrics;
    private final Timer queueTime;
    private final Timer transactionTime;

    public BookingAdmission(int limit, int totalLimit, int maxWaiting, long waitMs, MeterRegistry metrics) {
        this(limit, totalLimit, maxWaiting, waitMs, 2, metrics);
    }

    public BookingAdmission(int limit, int totalLimit, int maxWaiting, long waitMs, int userLimit,
                            MeterRegistry metrics) {
        this(limit, totalLimit, maxWaiting, waitMs, waitMs, userLimit, metrics);
    }

    // Leave at least half the default capacity available to other trips during a single-trip burst.
    @Autowired
    public BookingAdmission(@Value("${booking.max-in-flight-per-trip:2}") int limit,
                            @Value("${booking.max-in-flight-total:8}") int totalLimit,
                            @Value("${booking.max-waiting:168}") int maxWaiting,
                            @Value("${booking.admission-wait-ms:2000}") long waitMs,
                            @Value("${booking.global-wait-ms:500}") long globalWaitMs,
                            @Value("${booking.max-in-flight-per-user:2}") int userLimit,
                            MeterRegistry metrics) {
        if (limit < 1) throw new IllegalArgumentException("booking.max-in-flight-per-trip must be positive");
        if (userLimit < 1) throw new IllegalArgumentException("booking.max-in-flight-per-user must be positive");
        this.userLimit = userLimit;
        if (totalLimit < 1) throw new IllegalArgumentException("booking.max-in-flight-total must be positive");
        if (maxWaiting < 0 || waitMs < 0 || globalWaitMs < 0) throw new IllegalArgumentException("Negative booking queue limit");
        this.limit = limit;
        this.total = new Semaphore(totalLimit, true);
        this.waiting = new Semaphore(maxWaiting);
        // Waiters blocked by a trip may not consume the entire shared queue.
        this.tripWaiting = new Semaphore(maxWaiting - Math.min(totalLimit, maxWaiting / 4));
        // Leave a quarter of the transaction slots for trips without a local backlog.
        this.contested = new Semaphore(totalLimit - totalLimit / 4, true);
        this.waitMs = waitMs;
        this.globalWaitMs = globalWaitMs;
        this.metrics = metrics;
        this.queueTime = metrics.timer("booking.admission.wait");
        this.transactionTime = metrics.timer("booking.hold.transaction");
    }

    /** A hold: the caller's own limit first, then the trip and global gates. */
    public <T> T run(long tripId, long userId, Supplier<T> booking) {
        return runForUser(userId, () -> run(tripId, booking));
    }

    /**
     * Rejects a user's call at once while that user already has the limit in flight, so one account cannot fill
     * the shared queue. Never waits.
     */
    public <T> T runForUser(long userId, Supplier<T> command) {
        boolean[] entered = {false};
        userCalls.compute(userId, (id, current) -> {
            int calls = current == null ? 0 : current;
            if (calls >= userLimit) return current;
            entered[0] = true;
            return calls + 1;
        });
        if (!entered[0]) throw busy("user_full");
        try {
            return command.get();
        } finally {
            userCalls.compute(userId, (id, current) -> current == null || current <= 1 ? null : current - 1);
        }
    }

    public <T> T run(long tripId, Supplier<T> booking) {
        TripGate gate = gates.compute(tripId, (id, current) -> {
            if (current == null) current = new TripGate(limit);
            current.users++;
            return current;
        });
        boolean admitted = false;
        boolean contestedAcquired = false;
        try {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMs);
            boolean queued = !gate.permits.tryAcquire(0, TimeUnit.MILLISECONDS);
            if (queued) {
                if (waitMs == 0) throw busy("trip_full");
                if (!tripWaiting.tryAcquire()) throw busy("queue_full");
                try {
                    acquire(gate.permits, deadline, "trip_full", "queue_timeout");
                } finally {
                    tripWaiting.release();
                }
            }
            admitted = true;
            // Only the per-trip FIFO gets the longer burst budget. Both global gates share
            // the shorter cap and may never extend the original admission deadline.
            long now = System.nanoTime();
            long globalDeadline = now + Math.min(deadline - now, TimeUnit.MILLISECONDS.toNanos(globalWaitMs));
            if (queued) {
                acquire(contested, globalDeadline, "global_full", "global_timeout");
                contestedAcquired = true;
            }
            acquire(total, globalDeadline, "global_full", "global_timeout");
            try {
                return transactionTime.record(booking);
            } catch (UncategorizedSQLException failure) {
                // The default JDBC translator leaves PostgreSQL lock_timeout uncategorized.
                String state = failure.getSQLException().getSQLState();
                if ("57014".equals(state)) throw busy("db_timeout");
                if (!"55P03".equals(state)) throw failure;
                reject("db_lock");
                throw new CannotAcquireLockException("Booking lock unavailable", failure);
            } catch (PessimisticLockingFailureException failure) {
                reject("db_lock");
                throw failure;
            } catch (org.springframework.transaction.TransactionTimedOutException failure) {
                throw busy("db_timeout");
            } catch (QueryTimeoutException failure) {
                reject("db_timeout");
                throw failure;
            } catch (CannotGetJdbcConnectionException | CannotCreateTransactionException failure) {
                reject("db_connection");
                throw failure;
            } finally {
                total.release();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw busy("interrupted");
        } finally {
            if (contestedAcquired) contested.release();
            if (admitted) gate.permits.release();
            gates.compute(tripId, (id, current) -> --current.users == 0 ? null : current);
        }
    }

    private void acquire(Semaphore permits, long deadline, String full, String timeout) throws InterruptedException {
        // Timed tryAcquire honors FIFO even at zero. Wait for the trip before taking any global permit.
        if (permits.tryAcquire(0, TimeUnit.MILLISECONDS)) return;
        if (waitMs == 0) throw busy(full);
        if (!waiting.tryAcquire()) throw busy("queue_full");
        long start = System.nanoTime();
        try {
            long remaining = deadline - start;
            if (remaining <= 0 || !permits.tryAcquire(remaining, TimeUnit.NANOSECONDS)) throw busy(timeout);
        } finally {
            waiting.release();
            queueTime.record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
        }
    }

    private BookingBusyException busy(String reason) {
        reject(reason);
        return new BookingBusyException();
    }

    private void reject(String reason) {
        // Bounded labels only. Never tag a time series with a trip, user or idempotency key.
        metrics.counter("booking.hold.rejections", "reason", reason).increment();
    }
}
