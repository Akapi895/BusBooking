package com.example.busbooking.api;

import com.example.busbooking.reservation.internal.booking.BookingAdmission;
import com.example.busbooking.reservation.internal.booking.BookingBusyException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

class BookingAdmissionTest {
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

    @ParameterizedTest
    @CsvSource({"168, 4", "176, 0"})
    void distinguishesQueueOverflowFromTimeoutDuringASimultaneousBurst(int capacity, int rejected)
            throws Exception {
        // Hold the transactions open so that queue capacity is independent of database speed.
        var admission = new BookingAdmission(2, 8, capacity, 10000, metrics);
        var running = new CountDownLatch(8);
        var release = new CompletableFuture<Void>();
        var waiters = new ArrayList<Thread>();
        var outcomes = new ArrayList<FutureTask<Boolean>>();
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                for (int i = 0; i < 8; i++) {
                    int trip = Math.max(1, i); // Two on trip 1 and six on distinct trips.
                    workers.submit(() -> admission.run(trip, () -> {
                        running.countDown();
                        return release.join();
                    }));
                }
                assertThat(running.await(3, TimeUnit.SECONDS)).isTrue();
                // A burst of 160 for trip 1 and 20 for other trips, including the eight already running.
                for (int i = 0; i < 172; i++) {
                    int trip = i < 158 ? 1 : i;
                    var outcome = new FutureTask<>(() -> {
                        try {
                            return admission.run(trip, () -> true);
                        } catch (BookingBusyException busy) {
                            return false;
                        }
                    });
                    outcomes.add(outcome);
                    waiters.add(Thread.startVirtualThread(outcome));
                }
                org.awaitility.Awaitility.await().atMost(3, TimeUnit.SECONDS).until(() ->
                        waiters.stream().allMatch(t -> !t.isAlive() || t.getState() == Thread.State.TIMED_WAITING));
                assertThat(waiters.stream().filter(t -> !t.isAlive()).count()).isEqualTo(rejected);
            } finally {
                release.complete(null);
            }
            int successful = 0;
            for (var outcome : outcomes) {
                if (outcome.get(3, TimeUnit.SECONDS)) successful++;
            }
            assertThat(successful).isEqualTo(172 - rejected);
            assertThat(metrics.counter("booking.hold.rejections", "reason", "queue_full").count())
                    .isEqualTo(rejected);
        }
    }

    @Test
    void longerTripBudgetDoesNotExtendTheGlobalQueue() {
        var admission = new BookingAdmission(1, 1, 4, 2000, 10, 2, metrics);
        admission.run(1, () -> {
            org.junit.jupiter.api.Assertions.assertTimeout(java.time.Duration.ofSeconds(1), () ->
                    assertThatThrownBy(() -> admission.run(2, () -> "blocked"))
                            .isInstanceOf(BookingBusyException.class));
            return "done";
        });
        assertThat(admission.run(2, () -> "free")).isEqualTo("free");
        assertThat(metrics.get("booking.hold.rejections").tag("reason", "global_timeout").counter().count()).isEqualTo(1);
    }

    @Test
    void totalCapRejectsAnotherTripOnceHotTripsHoldEveryPermit() {
        var admission = new BookingAdmission(8, 2, 0, 0, metrics);
        // Nested calls keep the outer bookings in flight, like two trips waiting on their row locks.
        String result = admission.run(1, () -> admission.run(2, () -> {
            assertThatThrownBy(() -> admission.run(3, () -> "third")).isInstanceOf(BookingBusyException.class);
            return "second";
        }));
        assertThat(metrics.get("booking.hold.rejections").tag("reason", "global_full").counter().count()).isEqualTo(1);
        assertThat(result).isEqualTo("second");
        assertThat(admission.run(3, () -> "after")).isEqualTo("after");
    }

    @Test
    void otherTripCanWaitForAShortGlobalSpikeAndTimeoutReleasesItsTripPermit() throws Exception {
        var admission = new BookingAdmission(1, 1, 1, 5000, metrics);
        var result = new FutureTask<>(() -> admission.run(2, () -> "next"));
        Thread waiter = new Thread(result);
        admission.run(1, () -> {
            waiter.start();
            org.awaitility.Awaitility.await().atMost(3, TimeUnit.SECONDS)
                    .until(() -> waiter.getState() == Thread.State.TIMED_WAITING);
            return "first";
        });
        assertThat(result.get(2, TimeUnit.SECONDS)).isEqualTo("next");

        var shortWait = new BookingAdmission(1, 1, 1, 10, metrics);
        shortWait.run(1, () -> {
            assertThatThrownBy(() -> shortWait.run(2, () -> "blocked")).isInstanceOf(BookingBusyException.class);
            return "done";
        });
        assertThat(shortWait.run(2, () -> "free")).isEqualTo("free");
        assertThat(metrics.get("booking.hold.rejections").tag("reason", "global_timeout").counter().count()).isEqualTo(1);
    }

    @Test
    void perTripRejectionReturnsItsTotalPermit() {
        var admission = new BookingAdmission(1, 2, 0, 0, metrics);
        admission.run(1, () -> {
            assertThatThrownBy(() -> admission.run(1, () -> "same trip")).isInstanceOf(BookingBusyException.class);
            // The rejected same-trip attempt must not leak the second total permit.
            return admission.run(2, () -> "other trip");
        });
        assertThat(metrics.get("booking.hold.rejections").tag("reason", "trip_full").counter().count()).isEqualTo(1);
        assertThat(admission.run(1, () -> "free")).isEqualTo("free");
    }

    @Test
    void waitingForAHotTripDoesNotConsumeTheOtherTripsPermit() throws Exception {
        var admission = new BookingAdmission(1, 2, 1, 5000, metrics);
        var result = new CompletableFuture<String>();
        Thread waiter = new Thread(() -> {
            try {
                result.complete(admission.run(1, () -> "admitted"));
            } catch (RuntimeException failure) {
                result.completeExceptionally(failure);
            }
        });
        admission.run(1, () -> {
            waiter.start();
            org.awaitility.Awaitility.await().atMost(3, TimeUnit.SECONDS)
                    .until(() -> waiter.getState() == Thread.State.TIMED_WAITING);
            assertThatThrownBy(() -> admission.run(1, () -> "queue full")).isInstanceOf(BookingBusyException.class);
            return admission.run(2, () -> "other");
        });
        assertThat(result.get(2, TimeUnit.SECONDS)).isEqualTo("admitted");
        assertThat(metrics.get("booking.hold.rejections").tag("reason", "queue_full").counter().count()).isEqualTo(1);
        assertThat(metrics.get("booking.admission.wait").timer().count()).isEqualTo(1);
    }

    @Test
    void queueTimeoutAndInterruptionNeverStartABookingOrLeakPermits() {
        var admission = new BookingAdmission(1, 2, 1, 10, metrics);
        admission.run(1, () -> {
            assertThatThrownBy(() -> admission.run(1, () -> "timeout")).isInstanceOf(BookingBusyException.class);
            Thread.currentThread().interrupt();
            try {
                assertThatThrownBy(() -> admission.run(1, () -> "interrupted")).isInstanceOf(BookingBusyException.class);
            } finally {
                assertThat(Thread.interrupted()).isTrue();
            }
            return "first";
        });
        assertThat(metrics.get("booking.hold.rejections").tag("reason", "queue_timeout").counter().count()).isEqualTo(1);
        assertThat(metrics.get("booking.hold.rejections").tag("reason", "interrupted").counter().count()).isEqualTo(1);
        assertThat(admission.run(1, () -> "after")).isEqualTo("after");
    }

    @Test
    void tripBacklogLeavesRoomForAnUnrelatedWaiter() throws Exception {
        var admission = new BookingAdmission(1, 1, 4, 5000, metrics);
        var waiters = new ArrayList<Thread>();
        var completed = new java.util.concurrent.atomic.AtomicInteger();
        admission.run(1, () -> {
            for (int i = 0; i < 3; i++) {
                waiters.add(Thread.startVirtualThread(() -> admission.run(1, completed::incrementAndGet)));
            }
            org.awaitility.Awaitility.await().atMost(3, TimeUnit.SECONDS).until(() ->
                    waiters.stream().allMatch(t -> t.getState() == Thread.State.TIMED_WAITING));
            assertThatThrownBy(() -> admission.run(1, () -> "extra")).isInstanceOf(BookingBusyException.class);
            Thread regular = Thread.startVirtualThread(() -> admission.run(2, completed::incrementAndGet));
            waiters.add(regular);
            org.awaitility.Awaitility.await().atMost(3, TimeUnit.SECONDS)
                    .until(() -> regular.getState() == Thread.State.TIMED_WAITING);
            return "released";
        });
        for (Thread waiter : waiters) waiter.join(6000);
        assertThat(completed.get()).isEqualTo(4);
    }

    @Test
    void databaseFailuresAreCountedSeparatelyAndPropagated() {
        var admission = new BookingAdmission(1, 1, 0, 0, metrics);
        var failures = java.util.Map.of(
                "db_lock", new org.springframework.dao.CannotAcquireLockException("lock"),
                "db_timeout", new org.springframework.dao.QueryTimeoutException("timeout"),
                "db_connection", new org.springframework.transaction.CannotCreateTransactionException("connection"));
        failures.forEach((reason, error) -> {
            assertThatThrownBy(() -> admission.run(1, () -> { throw error; })).isSameAs(error);
            assertThat(metrics.get("booking.hold.rejections").tag("reason", reason).counter().count()).isEqualTo(1);
        });
        assertThat(metrics.get("booking.hold.transaction").timer().count()).isEqualTo(3);
    }

    @Test
    void unrelatedSqlStateDoesNotBecomeARetryableRejection() {
        var admission = new BookingAdmission(1, 1, 0, 0, metrics);
        var failure = new org.springframework.jdbc.UncategorizedSQLException(
                "test", null, new java.sql.SQLException("unrelated error", "XX000"));
        assertThatThrownBy(() -> admission.run(1, () -> { throw failure; })).isSameAs(failure);
        assertThat(metrics.find("booking.hold.rejections").counters()).isEmpty();
    }

    @Test
    void failingBookingReleasesBothLimits() {
        var admission = new BookingAdmission(1, 1, 0, 0, metrics);
        assertThatThrownBy(() -> admission.run(1, () -> { throw new IllegalStateException("db error"); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(admission.run(1, () -> "retry")).isEqualTo("retry");
    }

    @Test
    void oneUserGetsTwoCallsInFlightWhileOtherUsersAreUnaffected() {
        var admission = new BookingAdmission(8, 8, 0, 0, 2, metrics);
        // Nested calls keep the user's earlier requests in flight.
        String result = admission.run(1, 7, () -> admission.runForUser(7, () -> {
            assertThatThrownBy(() -> admission.run(2, 7, () -> "third")).isInstanceOf(BookingBusyException.class);
            assertThatThrownBy(() -> admission.runForUser(7, () -> "cancel")).isInstanceOf(BookingBusyException.class);
            return admission.run(1, 8, () -> "other user");
        }));
        assertThat(result).isEqualTo("other user");
        assertThat(metrics.get("booking.hold.rejections").tag("reason", "user_full").counter().count()).isEqualTo(2);
        assertThat(admission.runForUser(7, () -> "released")).isEqualTo("released");
    }

    @Test
    void aFailedCallReleasesTheUsersSlot() {
        var admission = new BookingAdmission(8, 8, 0, 0, 1, metrics);
        assertThatThrownBy(() -> admission.runForUser(7, () -> { throw new IllegalStateException("boom"); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(admission.runForUser(7, () -> "next")).isEqualTo("next");
    }
}
