package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.catalogue.api.coordination.TripResources;
import com.example.busbooking.catalogue.api.read.CatalogueQueries;
import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.catalogue.api.read.VehicleSummary;
import com.example.busbooking.catalogue.internal.domain.RouteStatus;
import com.example.busbooking.catalogue.internal.domain.VehicleStatus;
import com.example.busbooking.catalogue.internal.port.RouteRepository;
import com.example.busbooking.catalogue.internal.port.VehicleRepository;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Catalogue's published contracts: batch read views and the row locks trip assignment depends on. */
@Service
public class CatalogueReadService implements CatalogueQueries, TripResources {
    private final RouteRepository routes;
    private final VehicleRepository vehicles;
    private final CatalogueSnapshot snapshot;

    public CatalogueReadService(RouteRepository routes, VehicleRepository vehicles, CatalogueSnapshot snapshot) {
        this.routes = routes;
        this.vehicles = vehicles;
        this.snapshot = snapshot;
    }

    // The three reads below open no transaction of their own: served from the snapshot they need no connection,
    // and each fallback query runs in the repository's own short read-only transaction.

    @Override
    public List<Long> routeIdsBetween(Long originId, Long destinationId) {
        return snapshot.current().map(state -> state.routeIdsBetween(originId, destinationId))
                .orElseGet(() -> routes.idsBetween(originId, destinationId));
    }

    @Override
    public Map<Long, RouteSummary> routeSummaries(Collection<Long> routeIds) {
        var result = new LinkedHashMap<Long, RouteSummary>();
        var known = snapshot.current().map(CatalogueSnapshot.State::routes).orElse(Map.of());
        var missing = new ArrayList<Long>();
        for (Long id : distinct(routeIds)) {
            var entry = known.get(id);
            if (entry == null) missing.add(id); else result.put(id, entry.summary());
        }
        // Created on another instance since the last reload, or the snapshot is off.
        if (!missing.isEmpty()) routes.findAllById(missing).forEach(route -> result.put(route.id(), new RouteSummary(
                route.origin().name(), route.destination().name(), route.estimatedDurationMinutes())));
        return result;
    }

    @Override
    public Map<Long, VehicleSummary> vehicleSummaries(Collection<Long> vehicleIds) {
        var result = new LinkedHashMap<Long, VehicleSummary>();
        var known = snapshot.current().map(CatalogueSnapshot.State::vehicles).orElse(Map.of());
        var missing = new ArrayList<Long>();
        for (Long id : distinct(vehicleIds)) {
            var summary = known.get(id);
            if (summary == null) missing.add(id); else result.put(id, summary);
        }
        if (!missing.isEmpty()) vehicles.findAllById(missing).forEach(vehicle -> result.put(vehicle.id(), new VehicleSummary(
                vehicle.vehicleType(), vehicle.seatCapacity(), vehicle.operator().name())));
        return result;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public LockedRoute lockRoute(long routeId) {
        var route = routes.findByIdForUpdate(routeId)
                .orElseThrow(() -> new ResourceNotFoundException("Route not found with id: " + routeId));
        return new LockedRoute(route.id(), route.status() == RouteStatus.ACTIVE);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public LockedVehicle lockVehicle(long vehicleId) {
        var vehicle = vehicles.findByIdForUpdate(vehicleId)
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle not found with id: " + vehicleId));
        return new LockedVehicle(vehicle.id(), vehicle.seatCapacity(), vehicle.status() == VehicleStatus.ACTIVE);
    }

    private static List<Long> distinct(Collection<Long> ids) {
        return ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
    }
}
