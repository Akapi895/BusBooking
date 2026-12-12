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

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Catalogue's published contracts: batch read views and the row locks trip assignment depends on. */
@Service
public class CatalogueReadService implements CatalogueQueries, TripResources {
    private final RouteRepository routes;
    private final VehicleRepository vehicles;

    public CatalogueReadService(RouteRepository routes, VehicleRepository vehicles) {
        this.routes = routes;
        this.vehicles = vehicles;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> routeIdsBetween(Long originId, Long destinationId) {
        return routes.idsBetween(originId, destinationId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, RouteSummary> routeSummaries(Collection<Long> routeIds) {
        var result = new LinkedHashMap<Long, RouteSummary>();
        routes.findAllById(distinct(routeIds)).forEach(route -> result.put(route.id(), new RouteSummary(
                route.origin().name(), route.destination().name(), route.estimatedDurationMinutes())));
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, VehicleSummary> vehicleSummaries(Collection<Long> vehicleIds) {
        var result = new LinkedHashMap<Long, VehicleSummary>();
        vehicles.findAllById(distinct(vehicleIds)).forEach(vehicle -> result.put(vehicle.id(), new VehicleSummary(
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
