package com.example.busbooking.business;

import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.platform.api.PageResult;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.reservation.internal.trip.Trip;
import com.example.busbooking.reservation.internal.trip.TripQueryService;
import com.example.busbooking.reservation.internal.trip.TripRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Reservation's published trip reads: the bookable-trip search Discovery composes, and single-trip lookup. */
@ExtendWith(MockitoExtension.class)
class TripServiceTest {
    @Mock TripRepository tripRepository;
    private final io.micrometer.core.instrument.simple.SimpleMeterRegistry metrics =
            new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
    final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    final LocalDateTime now = LocalDateTime.of(2026, 1, 1, 7, 0);
    TripQueryService queries;

    @BeforeEach void wire() {
        queries = new TripQueryService(tripRepository, clock, 10, metrics);
    }

    Trip trip(long id) {
        LocalDateTime departure = LocalDateTime.of(2026, 10, 25, 8, 0);
        return new Trip(id, 1L, 2L, departure, departure.plusHours(2), new BigDecimal("150000"), 12, 40,
                TripStatus.SCHEDULED);
    }

    @Test
    void searchAndDetailsShareCapacityAndReleaseItAfterFailure() {
        var limited = new TripQueryService(tripRepository, clock, 2, metrics);
        when(tripRepository.findSnapshotById(10L)).thenAnswer(call -> {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> limited.searchBookable(null, null, 0, 20))
                    .isInstanceOf(org.springframework.dao.QueryTimeoutException.class);
            throw new IllegalStateException("read failed");
        });
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> limited.findTrip(10L))
                .isInstanceOf(IllegalStateException.class);
        verify(tripRepository, never()).firstBookable(any(), any(), any(), anyInt());
        assertThat(limited.findTrip(11L)).isEmpty();
        assertThat(metrics.get("trip.read.queue.timeouts").counter().count()).isEqualTo(1);
    }

    @Test
    void searchBookable_passesRouteIdsAndVietnamNowAndReturnsSnapshots() {
        LocalDate departureDate = LocalDate.of(2026, 10, 25);
        when(tripRepository.firstBookable(List.of(1L, 3L), departureDate, now, 20))
                .thenReturn(new PageResult<>(List.of(trip(10L).snapshot()), 0, 20, 1));

        var result = queries.searchBookable(List.of(1L, 3L), departureDate, 0, 20);

        assertThat(result.items()).containsExactly(trip(10L).snapshot());
        assertThat(metrics.get("trip.read.queue.wait").timer().count()).isEqualTo(1);
        assertThat(metrics.get("trip.read.query").tag("kind", "filtered").timer().count()).isEqualTo(1);
        assertThat(result.totalElements()).isEqualTo(1);
    }

    @Test
    void searchBookable_withoutRouteFilterDelegatesNull() {
        when(tripRepository.firstBookable(null, null, now, 20))
                .thenReturn(new PageResult<>(List.of(), 0, 20, 0));

        assertThat(queries.searchBookable(null, null, 0, 20).items()).isEmpty();

        verify(tripRepository).firstBookable(null, null, now, 20);
        verifyNoMoreInteractions(tripRepository);
    }

    @Test
    void laterPageUsesTheTransactionalSearch() {
        when(tripRepository.searchBookable(null, null, now, new PageQuery(2, 20)))
                .thenReturn(new PageResult<>(List.of(), 2, 20, 32));
        assertThat(queries.searchBookable(null, null, 2, 20).totalElements()).isEqualTo(32);
        verify(tripRepository).searchBookable(null, null, now, new PageQuery(2, 20));
        verifyNoMoreInteractions(tripRepository);
    }

    @Test
    void findTrip_returnsSnapshotOrEmpty() {
        when(tripRepository.findSnapshotById(10L)).thenReturn(Optional.of(trip(10L).snapshot()));
        when(tripRepository.findSnapshotById(99L)).thenReturn(Optional.empty());

        assertThat(queries.findTrip(10L)).contains(trip(10L).snapshot());
        assertThat(queries.findTrip(99L)).isEmpty();
    }

    @Test
    void listForAdmin_delegatesFilters() {
        LocalDate date = LocalDate.of(2026, 10, 25);
        var page = new PageQuery(2, 10);
        when(tripRepository.findForAdmin(1L, TripStatus.CANCELLED, date, page))
                .thenReturn(new PageResult<>(List.of(trip(4L).snapshot()), 2, 10, 21));

        assertThat(queries.listForAdmin(1L, TripStatus.CANCELLED, date, page))
                .isEqualTo(new PageResult<>(List.of(trip(4L).snapshot()), 2, 10, 21));
    }
}
