package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.catalogue.api.read.CatalogueQueries;
import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.catalogue.api.read.VehicleSummary;
import com.example.busbooking.catalogue.internal.port.RouteRepository;
import com.example.busbooking.catalogue.internal.port.VehicleRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Batched catalogue views for discovery and booking history. */
@Service
public class CatalogueReadService implements CatalogueQueries {
    private final RouteRepository routes;
    private final VehicleRepository vehicles;
    private final CatalogueSnapshot snapshot;

    public CatalogueReadService(RouteRepository routes, VehicleRepository vehicles, CatalogueSnapshot snapshot) {
        this.routes = routes;
        this.vehicles = vehicles;
        this.snapshot = snapshot;
    }

    // Snapshot hits share a periodic revision check. Fallback queries use repository transactions.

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
            if (entry == null) missing.add(id); else result.put(id, entry);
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

    private static List<Long> distinct(Collection<Long> ids) {
        return ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
    }
}
