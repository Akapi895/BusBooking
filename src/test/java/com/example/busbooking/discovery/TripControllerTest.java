package com.example.busbooking.discovery;

import com.example.busbooking.discovery.api.TripView;
import com.example.busbooking.discovery.internal.application.TripDiscovery;
import com.example.busbooking.discovery.internal.web.TripController;
import com.example.busbooking.platform.api.ApiException;
import com.example.busbooking.platform.api.PageResult;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

class TripControllerTest {
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    // 2026-06-15 10:00 in Vietnam.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-06-15T03:00:00Z"), ZoneOffset.UTC);

    @Test
    void invalidWaitBudgetFailsAtStartup() {
        assertThatThrownBy(() -> new TripController(mock(TripDiscovery.class), 0, CLOCK, metrics))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void waiterMayLeaveWithoutCancellingOrReplacingTheLeader(boolean interrupt) throws Exception {
        var discovery = mock(TripDiscovery.class);
        var controller = new TripController(discovery, 40, CLOCK, metrics);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var empty = new PageResult<TripView>(List.of(), 0, 20, 0);
        when(discovery.search(null, null, null, 0, 20)).thenAnswer(invocation -> {
            started.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("leader stayed blocked");
            return empty;
        }).thenReturn(empty);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var leader = pool.submit(() -> controller.searchTrips(null, null, null, 0, 20, false));
            try {
                assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
                var waiter = pool.submit(() -> {
                    if (interrupt) Thread.currentThread().interrupt();
                    try {
                        controller.searchTrips(null, null, null, 0, 20, false);
                        throw new AssertionError("expected 503");
                    } catch (ApiException failure) {
                        assertThat(Thread.currentThread().isInterrupted()).isEqualTo(interrupt);
                        return failure;
                    }
                });
                var failure = waiter.get(2, TimeUnit.SECONDS);
                assertThat(metrics.get("trip.read.coalescing.timeouts").counter().count())
                        .isEqualTo(interrupt ? 0 : 1);
                assertThat(failure.error().status()).isEqualTo(503);
                assertThat(failure.error().code()).isEqualTo("SERVICE_UNAVAILABLE");
                assertThat(failure.error().headers()).containsEntry("Retry-After", "1");
                assertThat(failure.getCause()).isInstanceOf(interrupt
                        ? InterruptedException.class : java.util.concurrent.TimeoutException.class);
                assertThatThrownBy(() -> controller.searchTrips(null, null, null, 0, 20, false))
                        .isInstanceOf(ApiException.class);
                verify(discovery).search(null, null, null, 0, 20);
            } finally {
                release.countDown();
            }
            assertThat(leader.get(2, TimeUnit.SECONDS).getStatusCode().value()).isEqualTo(200);
        }
        controller.searchTrips(null, null, null, 0, 20, false);
        verify(discovery, times(2)).search(null, null, null, 0, 20);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onlyOverlappingUnfilteredRequestsForTheSamePageShareAQuery(boolean fail) throws Exception {
        var discovery = mock(TripDiscovery.class);
        var controller = new TripController(discovery, 3000, CLOCK, metrics);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var follower = new AtomicReference<Thread>();
        var failure = new IllegalStateException("read failed");
        var empty = new PageResult<TripView>(List.of(), 0, 20, 0);
        when(discovery.search(null, null, null, 0, 20)).thenAnswer(invocation -> {
            started.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("test timed out");
            if (fail) throw failure;
            return empty;
        }).thenReturn(empty);
        when(discovery.search(1L, null, null, 0, 20)).thenReturn(empty);
        when(discovery.search(null, null, null, 1, 20)).thenReturn(new PageResult<>(List.of(), 1, 20, 0));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> controller.searchTrips(null, null, null, 0, 20, false));
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
            var two = pool.submit(() -> {
                follower.set(Thread.currentThread());
                return controller.searchTrips(null, null, null, 0, 20, true);
            });
            try {
                await().atMost(Duration.ofSeconds(2)).until(() -> follower.get() != null
                        && follower.get().getState() == Thread.State.TIMED_WAITING);
                controller.searchTrips(1L, null, null, 0, 20, false);
                controller.searchTrips(null, null, null, 1, 20, false);
            } finally {
                release.countDown();
            }
            for (var result : List.of(one, two)) {
                if (fail) {
                    assertThatThrownBy(() -> result.get(2, TimeUnit.SECONDS))
                            .isInstanceOf(ExecutionException.class).hasCause(failure);
                } else {
                    assertThat(result.get(2, TimeUnit.SECONDS).getBody()).isEmpty();
                }
            }
        }
        verify(discovery).search(null, null, null, 0, 20);
        verify(discovery).search(1L, null, null, 0, 20);
        verify(discovery).search(null, null, null, 1, 20);
        controller.searchTrips(null, null, null, 0, 20, false);
        verify(discovery, times(2)).search(null, null, null, 0, 20);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-06-13", "2027-06-16", "9999-12-31"})
    void departureDateOutsideTheSearchWindowIsRejected(String date) {
        var discovery = mock(TripDiscovery.class);
        var controller = new TripController(discovery, 40, CLOCK, metrics);
        assertThatThrownBy(() -> controller.searchTrips(null, null, LocalDate.parse(date), 0, 20, false))
                .isInstanceOf(TripController.DepartureDateOutOfRange.class);
        verifyNoInteractions(discovery);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-06-14", "2026-06-15", "2027-06-15"})
    void departureDateInsideTheSearchWindowIsSearched(String date) {
        var discovery = mock(TripDiscovery.class);
        when(discovery.search(null, null, LocalDate.parse(date), 0, 20)).thenReturn(new PageResult<>(List.of(), 0, 20, 0));
        var controller = new TripController(discovery, 40, CLOCK, metrics);
        assertThat(controller.searchTrips(null, null, LocalDate.parse(date), 0, 20, false).getStatusCode().value()).isEqualTo(200);
    }
}
