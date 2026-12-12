package com.example.busbooking.api;

import com.example.busbooking.core.internal.booking.BookingAdmission;
import com.example.busbooking.core.internal.booking.BookingBusyException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

class BookingAdmissionTest {
    @Test
    void totalCapRejectsAnotherTripOnceHotTripsHoldEveryPermit() {
        var admission = new BookingAdmission(8, 2, 0, 0);
        // Nested calls keep the outer bookings in flight, like two trips waiting on their row locks.
        String result = admission.run(1, () -> admission.run(2, () -> {
            assertThatThrownBy(() -> admission.run(3, () -> "third")).isInstanceOf(BookingBusyException.class);
            return "second";
        }));
        assertThat(result).isEqualTo("second");
        assertThat(admission.run(3, () -> "after")).isEqualTo("after");
    }

    @Test
    void perTripRejectionReturnsItsTotalPermit() {
        var admission = new BookingAdmission(1, 2, 0, 0);
        admission.run(1, () -> {
            assertThatThrownBy(() -> admission.run(1, () -> "same trip")).isInstanceOf(BookingBusyException.class);
            // The rejected same-trip attempt must not leak the second total permit.
            return admission.run(2, () -> "other trip");
        });
        assertThat(admission.run(1, () -> "free")).isEqualTo("free");
    }

    @Test
    void waitingForAHotTripDoesNotConsumeTheOtherTripsPermit() throws Exception {
        var admission = new BookingAdmission(1, 2, 1, 5000);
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
    }

    @Test
    void queueTimeoutAndInterruptionNeverStartABookingOrLeakPermits() {
        var admission = new BookingAdmission(1, 2, 1, 10);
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
        assertThat(admission.run(1, () -> "after")).isEqualTo("after");
    }

    @Test
    void failingBookingReleasesBothLimits() {
        var admission = new BookingAdmission(1, 1, 0, 0);
        assertThatThrownBy(() -> admission.run(1, () -> { throw new IllegalStateException("db error"); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(admission.run(1, () -> "retry")).isEqualTo("retry");
    }
}
