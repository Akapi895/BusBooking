package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.catalogue.api.read.VehicleSummary;
import com.example.busbooking.catalogue.internal.domain.Location;
import com.example.busbooking.catalogue.internal.port.LocationRepository;
import com.example.busbooking.catalogue.internal.port.RouteRepository;
import com.example.busbooking.catalogue.internal.port.VehicleRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Independent, lazily loaded public display data. Seat availability, price and status stay in Reservation. */
@Component
public class CatalogueSnapshot {
    record RouteEntry(long originId, long destinationId, RouteSummary summary) { }

    record State(Map<Long, RouteEntry> routes, Map<Long, VehicleSummary> vehicles) {
        List<Long> routeIdsBetween(Long originId, Long destinationId) {
            return routes.entrySet().stream()
                    .filter(route -> originId == null || route.getValue().originId() == originId)
                    .filter(route -> destinationId == null || route.getValue().destinationId() == destinationId)
                    .map(Map.Entry::getKey).toList();
        }
    }

    private final RouteRepository routes;
    private final VehicleRepository vehicles;
    private final LocalSnapshot<State> trips;
    private final LocalSnapshot<List<Location>> locations;

    @Autowired
    public CatalogueSnapshot(RouteRepository routes, VehicleRepository vehicles, LocationRepository locations,
                             ObjectProvider<Clock> clock, @Value("${catalogue.snapshot-ttl:30s}") Duration ttl,
                             MeterRegistry registry) {
        this(routes, vehicles, locations, clock.getIfAvailable(Clock::systemUTC), ttl, registry);
    }

    public CatalogueSnapshot(RouteRepository routes, VehicleRepository vehicles, LocationRepository locations,
                             Clock clock, Duration ttl, MeterRegistry registry) {
        this.routes = routes;
        this.vehicles = vehicles;
        this.trips = new LocalSnapshot<>("trips", clock, ttl, registry, this::load,
                data -> data.routes().size() + data.vehicles().size());
        this.locations = new LocalSnapshot<>("locations", clock, ttl, registry,
                () -> List.copyOf(locations.search("")), List::size);
    }

    Optional<State> current() {
        return trips.current();
    }

    Optional<List<Location>> publicLocations() {
        return locations.current();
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
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { invalidate.run(); }
            });
        } else {
            invalidate.run();
        }
    }

    private State load() {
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
        return new State(Map.copyOf(routeEntries), Map.copyOf(vehicleEntries));
    }
}
