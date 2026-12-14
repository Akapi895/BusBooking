package com.example.busbooking.discovery;

import com.example.busbooking.catalogue.api.read.CatalogueQueries;
import com.example.busbooking.reservation.api.read.TripReadQueries;
import com.example.busbooking.discovery.internal.application.TripDiscovery;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Boots Discovery alone: it runs on nothing but the reservation::read and catalogue::read contracts. */
@ApplicationModuleTest
@ActiveProfiles("test")
class DiscoveryModuleTest {
    @MockitoBean TripReadQueries trips;
    @MockitoBean CatalogueQueries catalogue;
    @Autowired TripDiscovery views;

    @Test
    void aRouteFilterMatchingNoRouteNeverQueriesTrips() {
        when(catalogue.routeIdsBetween(1L, 2L)).thenReturn(List.of());

        assertThat(views.search(1L, 2L, LocalDate.of(2099, 1, 1), 0, 20).items()).isEmpty();

        verifyNoInteractions(trips);
    }

    @Test
    void anUnknownTripIsNotFound() {
        when(trips.findTrip(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> views.detail(42L)).isInstanceOf(ResourceNotFoundException.class);
    }
}
