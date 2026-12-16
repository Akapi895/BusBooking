package com.example.busbooking.discovery;

import com.example.busbooking.catalogue.api.read.CatalogueQueries;
import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.catalogue.api.read.VehicleSummary;
import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.reservation.api.read.TripReadQueries;
import com.example.busbooking.discovery.internal.application.TripDiscovery;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** Boots Discovery alone: it runs on nothing but the reservation::read and catalogue::read contracts. */
@ApplicationModuleTest
@ActiveProfiles("test")
class DiscoveryModuleTest {
    @MockitoBean TripReadQueries trips;
    @MockitoBean CatalogueQueries catalogue;
    @TestBean(methodName = "java.time.Clock#systemUTC") Clock clock;
    @Autowired TripDiscovery views;

    @Test
    void aRouteFilterMatchingNoRouteNeverQueriesTrips() {
        when(catalogue.routeIdsBetween(1L, 2L)).thenReturn(List.of());

        assertThat(views.search(1L, 2L, LocalDate.of(2099, 1, 1), 0, 20).items()).isEmpty();

        verifyNoInteractions(trips);
    }

    @Test
    void historyMatchesOutOfOrderTripsByIdUsingOneLookupPerContract() {
        var departure = LocalDate.of(2026, 1, 1).atStartOfDay();
        var ids = List.of(1L, 2L);
        when(trips.findTrips(ids)).thenReturn(List.of(
                new TripSnapshot(2L, 20L, 22L, departure, departure.plusHours(1), null, 0, TripStatus.CANCELLED),
                new TripSnapshot(1L, 10L, 11L, departure, departure.plusHours(2), null, 0, TripStatus.COMPLETED)));
        when(catalogue.routeSummaries(List.of(20L, 10L))).thenReturn(Map.of(
                10L, new RouteSummary("A", "B", 120), 20L, new RouteSummary("B", "C", 60)));
        when(catalogue.vehicleSummaries(List.of(22L, 11L))).thenReturn(Map.of(
                11L, new VehicleSummary("BUS", 40, "North"), 22L, new VehicleSummary("BUS", 40, "South")));

        var page = views.summaries(ids);
        assertThat(page.get(1L).operatorName()).isEqualTo("North");
        assertThat(page.get(2L).destination()).isEqualTo("C");
        verify(trips).findTrips(ids);
        verify(catalogue).routeSummaries(List.of(20L, 10L));
        verify(catalogue).vehicleSummaries(List.of(22L, 11L));
        verifyNoMoreInteractions(trips, catalogue);
    }

    @Test
    void historyKeepsDepartureWhenCatalogueDataIsMissingAndSkipsAbsentTrips() {
        var departure = LocalDate.of(2032, 1, 1).atStartOfDay();
        when(trips.findTrips(List.of(1L))).thenReturn(List.of(
                new TripSnapshot(1L, 20L, 22L, departure, departure.plusHours(1), null, 0, TripStatus.CANCELLED)));
        var summary = views.summaries(List.of(1L)).get(1L);
        assertThat(summary.departureTime()).isEqualTo(departure);
        assertThat(summary.origin()).isNull();
        assertThat(summary.destination()).isNull();
        assertThat(summary.operatorName()).isNull();
        verify(catalogue).routeSummaries(List.of(20L));
        verify(catalogue).vehicleSummaries(List.of(22L));
        assertThat(views.summaries(List.of(99L))).isEmpty();
        verifyNoMoreInteractions(catalogue);
    }

    @Test
    void anUnknownTripIsNotFound() {
        when(trips.findTrip(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> views.detail(42L)).isInstanceOf(ResourceNotFoundException.class);
    }
}
