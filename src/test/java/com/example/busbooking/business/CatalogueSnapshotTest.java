package com.example.busbooking.business;

import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.catalogue.api.read.VehicleSummary;
import com.example.busbooking.catalogue.internal.application.CatalogueReadService;
import com.example.busbooking.catalogue.internal.application.CatalogueSnapshot;
import com.example.busbooking.catalogue.internal.domain.Location;
import com.example.busbooking.catalogue.internal.domain.OperatorSummary;
import com.example.busbooking.catalogue.internal.domain.Route;
import com.example.busbooking.catalogue.internal.domain.RouteStatus;
import com.example.busbooking.catalogue.internal.domain.Vehicle;
import com.example.busbooking.catalogue.internal.domain.VehicleStatus;
import com.example.busbooking.catalogue.internal.port.RouteRepository;
import com.example.busbooking.catalogue.internal.port.VehicleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CatalogueSnapshotTest {
    private final RouteRepository routes = mock(RouteRepository.class);
    private final VehicleRepository vehicles = mock(VehicleRepository.class);
    private final MutableClock clock = new MutableClock();
    private final Location hanoi = new Location(1L, "Ha Noi", "Ha Noi", "a");
    private final Location haiphong = new Location(2L, "Hai Phong", "Hai Phong", "b");
    private final Location danang = new Location(3L, "Da Nang", "Da Nang", "c");

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.clearSynchronization();
    }

    private CatalogueReadService service(Duration ttl) {
        when(routes.search(null, null, null)).thenReturn(List.of(route(10L, hanoi, haiphong, "Ha Noi"),
                route(11L, hanoi, danang, "Ha Noi"), route(12L, haiphong, danang, "Hai Phong")));
        when(vehicles.search("", null, null)).thenReturn(List.of(vehicle(20L, "Operator A")));
        return new CatalogueReadService(routes, vehicles, new CatalogueSnapshot(routes, vehicles, clock, ttl));
    }

    @Test
    void servesRepeatedTripViewsFromOneLoad() {
        var service = service(Duration.ofSeconds(30));
        for (int i = 0; i < 3; i++) {
            assertThat(service.routeIdsBetween(1L, null)).containsExactlyInAnyOrder(10L, 11L);
            assertThat(service.routeIdsBetween(null, 3L)).containsExactlyInAnyOrder(11L, 12L);
            assertThat(service.routeIdsBetween(1L, 2L)).containsExactly(10L);
            assertThat(service.routeIdsBetween(3L, 1L)).isEmpty();
            assertThat(service.routeSummaries(List.of(10L, 10L, 12L)))
                    .containsEntry(10L, new RouteSummary("Ha Noi", "Hai Phong", 120))
                    .containsEntry(12L, new RouteSummary("Hai Phong", "Da Nang", 120));
            assertThat(service.vehicleSummaries(List.of(20L)))
                    .containsEntry(20L, new VehicleSummary("SLEEPER", 40, "Operator A"));
        }
        verify(routes, times(1)).search(null, null, null);
        verify(vehicles, times(1)).search("", null, null);
        verify(routes, never()).idsBetween(any(), any());
        verify(routes, never()).findAllById(any());
        verify(vehicles, never()).findAllById(any());
    }

    @Test
    void readsOnlyUnknownIdsFromTheDatabase() {
        var service = service(Duration.ofSeconds(30));
        when(routes.findAllById(List.of(99L))).thenReturn(List.of(route(99L, danang, hanoi, "Da Nang")));
        when(vehicles.findAllById(List.of(98L))).thenReturn(List.of(vehicle(98L, "Operator B")));

        assertThat(service.routeSummaries(List.of(10L, 99L))).containsOnlyKeys(10L, 99L);
        assertThat(service.vehicleSummaries(List.of(20L, 98L))).containsOnlyKeys(20L, 98L)
                .containsEntry(98L, new VehicleSummary("SLEEPER", 40, "Operator B"));
        verify(routes).findAllById(List.of(99L));
        verify(vehicles).findAllById(List.of(98L));
    }

    @Test
    void reloadsAfterTheTtl() {
        var service = service(Duration.ofSeconds(30));
        service.routeSummaries(List.of(10L));
        clock.advance(Duration.ofSeconds(29));
        service.routeSummaries(List.of(10L));
        verify(routes, times(1)).search(null, null, null);
        clock.advance(Duration.ofSeconds(2));
        service.routeSummaries(List.of(10L));
        verify(routes, times(2)).search(null, null, null);
    }

    @Test
    void aCatalogueWriteIsVisibleOnlyAfterItCommits() {
        var snapshot = new CatalogueSnapshot(routes, vehicles, clock, Duration.ofMinutes(5));
        when(routes.search(null, null, null)).thenReturn(List.of(route(10L, hanoi, haiphong, "Ha Noi")));
        var service = new CatalogueReadService(routes, vehicles, snapshot);
        assertThat(service.routeSummaries(List.of(10L)).get(10L).origin()).isEqualTo("Ha Noi");

        when(routes.search(null, null, null)).thenReturn(List.of(route(10L, hanoi, haiphong, "Thu do Ha Noi")));
        TransactionSynchronizationManager.initSynchronization();
        snapshot.invalidateAfterCommit();
        assertThat(service.routeSummaries(List.of(10L)).get(10L).origin()).isEqualTo("Ha Noi");

        TransactionSynchronizationUtils.invokeAfterCommit(TransactionSynchronizationManager.getSynchronizations());
        TransactionSynchronizationManager.clearSynchronization();
        assertThat(service.routeSummaries(List.of(10L)).get(10L).origin()).isEqualTo("Thu do Ha Noi");
    }

    @Test
    void aZeroTtlReadsTheDatabaseEveryTime() {
        var service = service(Duration.ZERO);
        when(routes.idsBetween(1L, 2L)).thenReturn(List.of(10L));
        when(routes.findAllById(List.of(10L))).thenReturn(List.of(route(10L, hanoi, haiphong, "Ha Noi")));

        assertThat(service.routeIdsBetween(1L, 2L)).containsExactly(10L);
        assertThat(service.routeSummaries(List.of(10L))).containsOnlyKeys(10L);
        verify(routes, never()).search(any(), any(), any());
        verify(routes).idsBetween(1L, 2L);
    }

    private static Route route(long id, Location origin, Location destination, String originName) {
        var named = new Location(origin.id(), originName, origin.province(), origin.address());
        return new Route(id, named, destination, 120, RouteStatus.ACTIVE);
    }

    private static Vehicle vehicle(long id, String operator) {
        return new Vehicle(id, new OperatorSummary(1L, operator), "29A-" + id, "SLEEPER", 40, VehicleStatus.ACTIVE, null);
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-12T00:00:00Z");
        void advance(Duration step) { now = now.plus(step); }
        @Override public Instant instant() { return now; }
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
    }
}
