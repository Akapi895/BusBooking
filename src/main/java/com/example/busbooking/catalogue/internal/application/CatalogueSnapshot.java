package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.catalogue.api.read.VehicleSummary;
import com.example.busbooking.catalogue.internal.port.RouteRepository;
import com.example.busbooking.catalogue.internal.port.VehicleRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * In-memory copy of the display data trip views need (route endpoints and names, vehicle type and operator name),
 * so a public search costs one query (the trips) instead of four. Only display data: seats, prices and trip status
 * are always read from the database.
 *
 * <p>The copy is reloaded when older than {@code catalogue.snapshot-ttl} (0 turns it off). A catalogue write on this
 * instance invalidates it after commit; other instances see the change within the TTL. While one thread reloads,
 * the others keep using the previous copy.
 */
@Component
public class CatalogueSnapshot {
    record RouteEntry(long originId, long destinationId, RouteSummary summary) { }

    record State(long generation, Instant loadedAt, Map<Long, RouteEntry> routes, Map<Long, VehicleSummary> vehicles) {
        List<Long> routeIdsBetween(Long originId, Long destinationId) {
            return routes.entrySet().stream()
                    .filter(route -> originId == null || route.getValue().originId() == originId)
                    .filter(route -> destinationId == null || route.getValue().destinationId() == destinationId)
                    .map(Map.Entry::getKey).toList();
        }
    }

    private final RouteRepository routes;
    private final VehicleRepository vehicles;
    private final Clock clock;
    private final Duration ttl;
    private final AtomicLong generation = new AtomicLong();
    private final ReentrantLock reload = new ReentrantLock();
    private volatile State state;

    @Autowired
    public CatalogueSnapshot(RouteRepository routes, VehicleRepository vehicles, ObjectProvider<Clock> clock,
                             @Value("${catalogue.snapshot-ttl:30s}") Duration ttl) {
        // The platform clock is absent when the catalogue module is bootstrapped on its own (module tests).
        this(routes, vehicles, clock.getIfAvailable(Clock::systemUTC), ttl);
    }

    public CatalogueSnapshot(RouteRepository routes, VehicleRepository vehicles, Clock clock, Duration ttl) {
        this.routes = routes;
        this.vehicles = vehicles;
        this.clock = clock;
        this.ttl = ttl;
    }

    /** The current copy, reloading it first if needed; empty when the snapshot is turned off. */
    Optional<State> current() {
        if (ttl.isZero() || ttl.isNegative()) return Optional.empty();
        State seen = state;
        if (fresh(seen)) return Optional.of(seen);
        if (seen != null && !reload.tryLock()) return Optional.of(seen); // someone else is reloading
        if (seen == null) reload.lock();                                    // first load: wait for it
        try {
            State latest = state;
            if (fresh(latest)) return Optional.of(latest);
            long loading = generation.get();
            State loaded = load(loading);
            // A write committed during the load leaves it stale: it is used once, then reloaded.
            state = loaded;
            return Optional.of(loaded);
        } finally {
            reload.unlock();
        }
    }

    /** Call inside a catalogue write; the copy is dropped once the write commits. */
    public void invalidateAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { generation.incrementAndGet(); }
            });
        } else {
            generation.incrementAndGet();
        }
    }

    private boolean fresh(State candidate) {
        return candidate != null && candidate.generation() == generation.get()
                && candidate.loadedAt().plus(ttl).isAfter(clock.instant());
    }

    private State load(long loadingGeneration) {
        Map<Long, RouteEntry> routeEntries = new HashMap<>();
        for (var route : routes.search(null, null, null)) {
            routeEntries.put(route.id(), new RouteEntry(route.origin().id(), route.destination().id(),
                    new RouteSummary(route.origin().name(), route.destination().name(), route.estimatedDurationMinutes())));
        }
        Map<Long, VehicleSummary> vehicleEntries = new HashMap<>();
        for (var vehicle : vehicles.search("", null, null)) {
            vehicleEntries.put(vehicle.id(), new VehicleSummary(vehicle.vehicleType(), vehicle.seatCapacity(),
                    vehicle.operator().name()));
        }
        return new State(loadingGeneration, clock.instant(), Map.copyOf(routeEntries), Map.copyOf(vehicleEntries));
    }
}
