package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.catalogue.api.read.VehicleSummary;
import com.example.busbooking.catalogue.internal.domain.Location;
import com.example.busbooking.catalogue.internal.port.CatalogueRevisions;
import com.example.busbooking.catalogue.internal.port.LocationRepository;
import com.example.busbooking.catalogue.internal.port.RouteRepository;
import com.example.busbooking.catalogue.internal.port.VehicleRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.dao.DataAccessException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/** Independent public display data. Seat availability, price and status stay in Reservation. */
@Component
public class CatalogueSnapshot {
    record Endpoints(long originId, long destinationId) { }

    record State(Map<Long, RouteSummary> routes, Map<Long, VehicleSummary> vehicles,
                 Map<Endpoints, Long> byEndpoints, Map<Long, List<Long>> byOrigin,
                 Map<Long, List<Long>> byDestination) {
        List<Long> routeIdsBetween(Long originId, Long destinationId) {
            if (originId != null && destinationId != null) {
                Long id = byEndpoints.get(new Endpoints(originId, destinationId));
                return id == null ? List.of() : List.of(id);
            }
            if (originId != null) return byOrigin.getOrDefault(originId, List.of());
            if (destinationId != null) return byDestination.getOrDefault(destinationId, List.of());
            return List.copyOf(routes.keySet());
        }
    }

    private final RouteRepository routes;
    private final VehicleRepository vehicles;
    private final LocalSnapshot<State> trips;
    private final LocalSnapshot<List<Location>> locations;
    private final Clock clock;
    private final boolean enabled;
    private final CatalogueRevisions revisions;
    private final Duration checkInterval;
    private final Counter checkFailures;
    private final ReentrantLock checking = new ReentrantLock();
    private final AtomicLong localChanges = new AtomicLong();
    private volatile long verifiedLocalChanges;
    private volatile Instant nextCheck = Instant.MIN;
    private volatile Instant verifiedAt;
    private CatalogueRevisions.Revision observed;

    @Autowired
    public CatalogueSnapshot(RouteRepository routes, VehicleRepository vehicles, LocationRepository locations,
                             ObjectProvider<Clock> clock, @Value("${catalogue.snapshot-ttl:30s}") Duration ttl,
                             MeterRegistry registry, CatalogueRevisions revisions,
                             @Value("${catalogue.revision-interval}") Duration checkInterval) {
        this(routes, vehicles, locations, clock.getIfAvailable(Clock::systemUTC), ttl, registry, revisions, checkInterval);
    }

    public CatalogueSnapshot(RouteRepository routes, VehicleRepository vehicles, LocationRepository locations,
                             Clock clock, Duration ttl, MeterRegistry registry,
                             CatalogueRevisions revisions, Duration checkInterval) {
        if (checkInterval.isNegative() || checkInterval.isZero()) {
            throw new IllegalArgumentException("catalogue.revision-interval must be positive");
        }
        this.clock = clock;
        this.enabled = ttl.isPositive();
        this.revisions = revisions;
        this.checkInterval = checkInterval;
        this.checkFailures = registry.counter("catalogue.cache.revision.failures");
        this.routes = routes;
        this.vehicles = vehicles;
        this.trips = new LocalSnapshot<>("trips", clock, ttl, registry, this::load,
                data -> data.routes().size() + data.vehicles().size());
        this.locations = new LocalSnapshot<>("locations", clock, ttl, registry,
                () -> List.copyOf(locations.search("")), List::size);
    }

    Optional<State> current() {
        if (!canUseCache()) return Optional.empty();
        return trips.current(verifiedAt);
    }

    Optional<List<Location>> publicLocations() {
        if (!canUseCache()) return Optional.empty();
        return locations.current(verifiedAt);
    }

    // Never publish uncommitted data or wait for a revision check while holding a database connection.
    private boolean canUseCache() {
        if (!enabled || TransactionSynchronizationManager.isActualTransactionActive()) return false;
        if (revisionCheckDue(clock.instant())) checkRevision();
        return verifiedAt != null;
    }

    private boolean revisionCheckDue(Instant now) {
        return localChanges.get() != verifiedLocalChanges || !now.isBefore(nextCheck);
    }

    // Probe before reloading after a local commit so the next interval sees the same revision.
    private void checkRevision() {
        // Readers wait for the baseline or a local commit's revision before reloading.
        if (verifiedAt == null || localChanges.get() != verifiedLocalChanges) checking.lock();
        else if (!checking.tryLock()) return;
        try {
            Instant now = clock.instant();
            if (!revisionCheckDue(now)) return;
            long changes = localChanges.get();
            verify(now);
            nextCheck = clock.instant().plus(checkInterval);
            // Even on failure, keep the polling interval instead of retrying on every read.
            verifiedLocalChanges = changes;
        } finally {
            checking.unlock();
        }
    }

    private void verify(Instant now) {
        try {
            var latest = revisions.read();
            if (observed != null) {
                if (latest.trips() != observed.trips()) trips.invalidate();
                if (latest.locations() != observed.locations()) locations.invalidate();
            }
            observed = latest;
            verifiedAt = now;
        } catch (DataAccessException unavailable) {
            checkFailures.increment();
            // Never extend freshness on failure. Without a baseline, bypass both caches.
        }
    }

    public void invalidateAfterCommit() {
        afterCommit(trips::invalidate);
    }

    void invalidateLocationsAfterCommit() {
        afterCommit(() -> {
            locations.invalidate();
            trips.invalidate(); // route summaries include location names
        });
    }

    private void afterCommit(Runnable invalidate) {
        if (!enabled) return;
        Runnable committed = () -> {
            invalidate.run();
            localChanges.incrementAndGet();
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { committed.run(); }
            });
        } else {
            committed.run();
        }
    }

    private State load() {
        Map<Long, RouteSummary> routeEntries = new HashMap<>();
        Map<Long, List<Long>> byOrigin = new HashMap<>();
        Map<Long, List<Long>> byDestination = new HashMap<>();
        Map<Endpoints, Long> byEndpoints = new HashMap<>();
        for (var route : routes.search(null, null, null)) {
            // V2 enforces one route for each ordered pair, including inactive routes.
            byEndpoints.put(new Endpoints(route.origin().id(), route.destination().id()), route.id());
            byOrigin.computeIfAbsent(route.origin().id(), ignored -> new ArrayList<>()).add(route.id());
            byDestination.computeIfAbsent(route.destination().id(), ignored -> new ArrayList<>()).add(route.id());
            routeEntries.put(route.id(), new RouteSummary(route.origin().name(), route.destination().name(),
                    route.estimatedDurationMinutes()));
        }
        Map<Long, VehicleSummary> vehicleEntries = new HashMap<>();
        for (var vehicle : vehicles.search("", null, null)) {
            vehicleEntries.put(vehicle.id(), new VehicleSummary(vehicle.vehicleType(), vehicle.seatCapacity(),
                    vehicle.operator().name()));
        }
        // Keep the HashMap buckets for dense endpoint pairs. No mutable reference escapes this load.
        return new State(Map.copyOf(routeEntries), Map.copyOf(vehicleEntries), Collections.unmodifiableMap(byEndpoints),
                freeze(byOrigin), freeze(byDestination));
    }

    private static Map<Long, List<Long>> freeze(Map<Long, List<Long>> index) {
        index.replaceAll((id, routes) -> List.copyOf(routes));
        return Map.copyOf(index);
    }
}
