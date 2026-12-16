package com.example.busbooking.business;

import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.catalogue.api.read.VehicleSummary;
import com.example.busbooking.catalogue.internal.application.CatalogueReadService;
import com.example.busbooking.catalogue.internal.application.CatalogueSnapshot;
import com.example.busbooking.catalogue.internal.application.LocationService;
import com.example.busbooking.catalogue.internal.port.LocationRepository;
import com.example.busbooking.catalogue.internal.port.CatalogueRevisions;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import com.example.busbooking.catalogue.internal.domain.Location;
import com.example.busbooking.catalogue.internal.domain.OperatorSummary;
import com.example.busbooking.catalogue.internal.domain.Route;
import com.example.busbooking.catalogue.internal.domain.RouteStatus;
import com.example.busbooking.catalogue.internal.domain.Vehicle;
import com.example.busbooking.catalogue.internal.domain.VehicleStatus;
import com.example.busbooking.catalogue.internal.port.RouteRepository;
import com.example.busbooking.catalogue.internal.port.VehicleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CatalogueSnapshotTest {
    private final RouteRepository routes = mock(RouteRepository.class);
    private final LocationRepository locations = mock(LocationRepository.class);
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final VehicleRepository vehicles = mock(VehicleRepository.class);
    private final MutableClock clock = new MutableClock();
    private final CatalogueRevisions revisions = mock(CatalogueRevisions.class);

    @BeforeEach
    void initialRevision() {
        when(revisions.read()).thenReturn(new CatalogueRevisions.Revision(0, 0));
    }

    private CatalogueSnapshot snapshot(Duration ttl) {
        return new CatalogueSnapshot(routes, vehicles, locations, clock, ttl, metrics, revisions, Duration.ofSeconds(1));
    }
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
        return new CatalogueReadService(routes, vehicles, snapshot(ttl));
    }

    private LocationService locationService(Duration ttl) {
        return new LocationService(locations, snapshot(ttl), mock(AuditRecorder.class));
    }

    @Test
    void remoteRevisionsAreSharedAcrossLookupsAndInvalidateOnlyAffectedSnapshots() {
        var snapshot = snapshot(Duration.ofMinutes(5));
        var service = new LocationService(locations, snapshot, mock(AuditRecorder.class));
        var catalogue = new CatalogueReadService(routes, vehicles, snapshot);
        when(locations.search("")).thenReturn(List.of(hanoi), List.of(hanoi, danang));
        when(routes.search(null, null, null)).thenReturn(List.of(), List.of(route(12L, hanoi, danang, "Ha Noi")));
        assertThat(service.publicSearch(null)).containsOnly(hanoi);
        assertThat(catalogue.routeIdsBetween(1L, 3L)).isEmpty();
        verify(revisions).read();
        when(revisions.read()).thenReturn(new CatalogueRevisions.Revision(1, 0));
        clock.advance(Duration.ofMillis(999));
        assertThat(catalogue.routeIdsBetween(1L, 3L)).isEmpty();
        clock.advance(Duration.ofMillis(1));
        assertThat(catalogue.routeIdsBetween(1L, 3L)).containsExactly(12L);
        assertThat(catalogue.routeIdsBetween(1L, null)).containsExactly(12L);
        assertThat(catalogue.routeIdsBetween(null, 3L)).containsExactly(12L);
        assertThat(service.publicSearch(null)).containsOnly(hanoi);
        verify(locations).search("");
        when(revisions.read()).thenReturn(new CatalogueRevisions.Revision(2, 1));
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.publicSearch(null)).containsExactly(hanoi, danang);
        catalogue.routeIdsBetween(1L, 3L);
        verify(routes, times(3)).search(null, null, null);
        verify(revisions, times(3)).read();
    }

    @Test
    void revisionFailureBypassesUninitializedCacheAndRetriesWithoutLosingChanges() {
        var service = locationService(Duration.ofMinutes(5));
        var failure = new DataAccessResourceFailureException("unavailable");
        when(revisions.read()).thenThrow(failure).thenReturn(new CatalogueRevisions.Revision(0, 0))
                .thenThrow(failure).thenReturn(new CatalogueRevisions.Revision(1, 1));
        when(locations.search("")).thenReturn(List.of(hanoi), List.of(danang), List.of(haiphong));
        assertThat(service.publicSearch(null)).containsOnly(hanoi);
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.publicSearch(null)).containsOnly(danang);
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.publicSearch(null)).containsOnly(danang);
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.publicSearch(null)).containsOnly(haiphong);
        assertThat(metrics.get("catalogue.cache.revision.failures").counter().count()).isEqualTo(2);
    }

    @Test
    void transactionReadsNeverPopulateSharedCache() {
        var service = locationService(Duration.ofSeconds(30));
        when(locations.search("")).thenReturn(List.of(danang), List.of(hanoi));
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThat(service.publicSearch(null)).containsOnly(danang);
            verifyNoInteractions(revisions);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        assertThat(service.publicSearch(null)).containsOnly(hanoi);
    }

    @Test
    void cachesOnlyUnfilteredPublicLocationsWithoutLoadingTrips() {
        var service = locationService(Duration.ofSeconds(30));
        when(locations.search("")).thenReturn(List.of(hanoi, danang));
        when(locations.search("Ha Noi")).thenReturn(List.of(hanoi));
        assertThat(service.publicSearch(null)).containsExactly(hanoi, danang);
        assertThat(service.publicSearch("  ")).containsExactly(hanoi, danang);
        verify(locations).search("");
        assertThat(service.publicSearch("  Ha  Noi ")).containsExactly(hanoi);
        service.search(""); // admin reads the database
        verify(locations, times(2)).search("");
        verifyNoInteractions(routes, vehicles);
        assertThat(metrics.get("catalogue.cache.requests").tags("cache","locations","result","hit").counter().count()).isOne();
        assertThat(metrics.get("catalogue.cache.requests").tags("cache","locations","result","miss").counter().count()).isOne();
        assertThat(metrics.get("catalogue.cache.size").tag("cache","locations").gauge().value()).isEqualTo(2);
        clock.advance(Duration.ofSeconds(30));
        service.publicSearch(null);
        assertThat(metrics.get("catalogue.cache.reload").tag("cache","locations").timer().count()).isOne();
    }

    @Test
    void committedLocationChangesInvalidateBothSnapshots() {
        var snapshot = snapshot(Duration.ofMinutes(1));
        var service = new LocationService(locations, snapshot, mock(AuditRecorder.class));
        var catalogue = new CatalogueReadService(routes, vehicles, snapshot);
        when(locations.search("")).thenReturn(List.of(hanoi), List.of(hanoi, danang));
        when(locations.save(any())).thenReturn(danang);
        service.publicSearch(null);
        catalogue.routeIdsBetween(1L, null);
        TransactionSynchronizationManager.initSynchronization();
        service.create(new com.example.busbooking.catalogue.internal.application.SaveLocationCommand("Da Nang","Da Nang","c"));
        assertThat(service.publicSearch("")).containsExactly(hanoi);
        TransactionSynchronizationUtils.invokeAfterCommit(TransactionSynchronizationManager.getSynchronizations());
        TransactionSynchronizationManager.clearSynchronization();
        assertThat(service.publicSearch(null)).containsExactly(hanoi, danang);
        catalogue.routeIdsBetween(1L, null);
        verify(routes, times(2)).search(null,null,null);
        for (var name : List.of("trips","locations")) {
            assertThat(metrics.get("catalogue.cache.invalidations").tag("cache",name).counter().count()).isOne();
        }
    }

    @Test
    void slowRevisionCheckDoesNotBlockWarmReadersAndPublishesNewGeneration() throws Exception {
        var service = locationService(Duration.ofSeconds(30));
        when(locations.search("")).thenReturn(List.of(hanoi), List.of(danang));
        assertThat(service.publicSearch(null)).containsOnly(hanoi);
        var checking = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        when(revisions.read()).thenAnswer(call -> {
            checking.countDown();
            if (!resume.await(5, TimeUnit.SECONDS)) throw new AssertionError("check timed out");
            return new CatalogueRevisions.Revision(1, 1);
        });
        clock.advance(Duration.ofSeconds(1));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var checker = pool.submit(() -> service.publicSearch(null));
            try {
                assertThat(checking.await(3, TimeUnit.SECONDS)).isTrue();
                var reader = pool.submit(() -> service.publicSearch(null));
                assertThat(reader.get(2, TimeUnit.SECONDS)).containsOnly(hanoi);
            } finally {
                resume.countDown();
            }
            assertThat(checker.get(3, TimeUnit.SECONDS)).containsOnly(danang);
            assertThat(service.publicSearch(null)).containsOnly(danang);
        }
        verify(revisions, times(2)).read();
    }

    @Test
    void onlyOneReaderRefreshesExpiredLocationsDuringRevisionOutage() throws Exception {
        var service = locationService(Duration.ofSeconds(30));
        var loading = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        when(locations.search("")).thenReturn(List.of(hanoi)).thenAnswer(call -> {
            loading.countDown();
            if (!resume.await(5, TimeUnit.SECONDS)) throw new AssertionError("reload timed out");
            return List.of(danang);
        });
        service.publicSearch(null);
        when(revisions.read()).thenThrow(new DataAccessResourceFailureException("unavailable"));
        clock.advance(Duration.ofSeconds(31));
        try (var pool = Executors.newSingleThreadExecutor()) {
            var refresh = pool.submit(() -> service.publicSearch(null));
            try {
                assertThat(loading.await(3, TimeUnit.SECONDS)).isTrue();
                assertThat(service.publicSearch(null)).containsExactly(hanoi);
                assertThat(metrics.get("catalogue.cache.requests").tags("cache", "locations", "result", "stale")
                        .counter().count()).isOne();
            } finally {
                resume.countDown();
            }
            assertThat(refresh.get(3, TimeUnit.SECONDS)).containsExactly(danang);
        }
        verify(locations, times(2)).search("");
    }

    @Test
    void reportsFailedLoadAndRetriesOnNextRead() {
        var service = locationService(Duration.ofSeconds(30));
        when(locations.search("")).thenThrow(new IllegalStateException()).thenReturn(List.of(hanoi));
        assertThatThrownBy(() -> service.publicSearch(null)).isInstanceOf(IllegalStateException.class);
        assertThat(service.publicSearch(null)).containsExactly(hanoi);
        assertThat(metrics.get("catalogue.cache.failures").tag("cache","locations").counter().count()).isOne();
    }

    @Test
    void zeroTtlBypassesLocationCache() {
        var service = locationService(Duration.ZERO);
        service.publicSearch(null);
        service.publicSearch(null);
        verify(locations, times(2)).search("");
        assertThat(metrics.get("catalogue.cache.reload").tag("cache","locations").timer().count()).isZero();
    }

    @Test
    void servesRepeatedTripViewsFromOneLoad() {
        var service = service(Duration.ofSeconds(30));
        for (int i = 0; i < 3; i++) {
            assertThat(service.routeIdsBetween(1L, null)).containsExactlyInAnyOrder(10L, 11L);
            assertThat(service.routeIdsBetween(null, 3L)).containsExactlyInAnyOrder(11L, 12L);
            assertThat(service.routeIdsBetween(1L, 2L)).containsExactly(10L);
            assertThat(service.routeIdsBetween(3L, 1L)).isEmpty();
            assertThat(service.routeIdsBetween(null, null)).containsExactlyInAnyOrder(10L, 11L, 12L);
            assertThat(service.routeIdsBetween(3L, null)).isEmpty();
            assertThat(service.routeIdsBetween(null, 1L)).isEmpty();
            assertThatThrownBy(() -> service.routeIdsBetween(1L, null).clear())
                    .isInstanceOf(UnsupportedOperationException.class);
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
    void unchangedRevisionRenewsSnapshotAndFailureFallsBackToTtlSinceLastVerification() {
        var service = service(Duration.ofSeconds(30));
        service.routeSummaries(List.of(10L));
        clock.advance(Duration.ofSeconds(29));
        service.routeSummaries(List.of(10L));
        verify(routes, times(1)).search(null, null, null);
        when(revisions.read()).thenThrow(new DataAccessResourceFailureException("unavailable"));
        clock.advance(Duration.ofSeconds(2));
        service.routeSummaries(List.of(10L));
        verify(routes, times(1)).search(null, null, null);
        clock.advance(Duration.ofSeconds(28));
        service.routeSummaries(List.of(10L));
        verify(routes, times(2)).search(null, null, null);
    }

    @Test
    void aCatalogueWriteIsVisibleOnlyAfterItCommits() {
        var snapshot = snapshot(Duration.ofMinutes(5));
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
    void localCommitReloadsTheSnapshotOnlyOnceAndRemoteChangesStillInvalidate() {
        var snapshot = snapshot(Duration.ofMinutes(5));
        var service = new CatalogueReadService(routes, vehicles, snapshot);
        when(routes.search(null, null, null)).thenReturn(
                List.of(route(10L, hanoi, haiphong, "Initial")),
                List.of(route(10L, hanoi, haiphong, "Local")),
                List.of(route(10L, hanoi, haiphong, "Remote")));
        assertThat(service.routeSummaries(List.of(10L)).get(10L).origin()).isEqualTo("Initial");

        when(revisions.read()).thenReturn(new CatalogueRevisions.Revision(1, 0));
        snapshot.invalidateAfterCommit();
        assertThat(service.routeSummaries(List.of(10L)).get(10L).origin()).isEqualTo("Local");
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.routeSummaries(List.of(10L)).get(10L).origin()).isEqualTo("Local");
        verify(routes, times(2)).search(null, null, null);

        when(revisions.read()).thenReturn(new CatalogueRevisions.Revision(2, 0));
        clock.advance(Duration.ofSeconds(1));
        assertThat(service.routeSummaries(List.of(10L)).get(10L).origin()).isEqualTo("Remote");
        verify(routes, times(3)).search(null, null, null);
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
        verifyNoInteractions(revisions);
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
