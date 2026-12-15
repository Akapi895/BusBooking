package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.platform.api.BusinessException;
import com.example.busbooking.catalogue.internal.domain.DuplicateRouteException;
import com.example.busbooking.catalogue.internal.domain.Location;
import com.example.busbooking.catalogue.internal.port.LocationRepository;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import com.example.busbooking.catalogue.internal.domain.Route;
import com.example.busbooking.catalogue.internal.domain.RouteEndpointsLockedException;
import com.example.busbooking.catalogue.internal.domain.RouteInUseException;
import com.example.busbooking.catalogue.internal.port.RouteRepository;
import com.example.busbooking.catalogue.internal.domain.RouteStatus;
import com.example.busbooking.catalogue.api.coordination.CatalogueUsageGuard;
import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class RouteService {
    private final RouteRepository routes;
    private final LocationRepository locations;
    private final CatalogueUsageGuard usage;
    private final AuditRecorder audit;
    private final CatalogueSnapshot snapshot;

    public RouteService(RouteRepository routes, LocationRepository locations, CatalogueUsageGuard usage,
                        AuditRecorder audit, CatalogueSnapshot snapshot) {
        this.snapshot = snapshot;
        this.routes = routes;
        this.locations = locations;
        this.usage = usage;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Route> search(Long originId, Long destinationId, RouteStatus status) {
        requireOptionalPositive(originId, "originId");
        requireOptionalPositive(destinationId, "destinationId");
        return routes.search(originId, destinationId, status);
    }

    @Transactional
    public Route create(SaveRouteCommand command) {
        Route route = validated(command, null, RouteStatus.ACTIVE);
        requireUnique(route, null);
        snapshot.invalidateAfterCommit();
        Route saved = routes.save(route);
        audit.record(AuditEvent.succeeded("route.created", "route", saved.id()));
        return saved;
    }

    @Transactional
    public Route update(Long routeId, SaveRouteCommand command) {
        if (routeId == null || routeId <= 0) {
            throw new ResourceNotFoundException("Route not found with id: " + routeId);
        }
        Route current = routes.findByIdForUpdate(routeId)
                .orElseThrow(() -> new ResourceNotFoundException("Route not found with id: " + routeId));
        if (command == null || command.status() == null) {
            throw new BusinessException("status is required");
        }
        Route replacement = validated(command, routeId, command.status());
        boolean endpointsChanged = !current.origin().id().equals(replacement.origin().id())
                || !current.destination().id().equals(replacement.destination().id());
        if (endpointsChanged && usage.routeHasAnyTrips(routeId)) {
            throw new RouteEndpointsLockedException();
        }
        requireUnique(replacement, routeId);
        if (current.status() == RouteStatus.ACTIVE && replacement.status() == RouteStatus.INACTIVE
                && usage.routeHasOperationalTrips(routeId)) {
            throw new RouteInUseException();
        }
        snapshot.invalidateAfterCommit();
        Route saved = routes.save(replacement);
        audit.record(AuditEvent.succeeded("route.updated", "route", routeId)
                .with("status", saved.status()).with("endpoints_changed", endpointsChanged));
        return saved;
    }

    private Route validated(SaveRouteCommand command, Long id, RouteStatus status) {
        if (command == null) throw new BusinessException("Route data is required");
        if (command.originId() == null || command.originId() <= 0) {
            throw new BusinessException("originId must be a positive number");
        }
        if (command.destinationId() == null || command.destinationId() <= 0) {
            throw new BusinessException("destinationId must be a positive number");
        }
        if (command.originId().equals(command.destinationId())) {
            throw new BusinessException("originId and destinationId must be different");
        }
        if (command.estimatedDurationMinutes() == null || command.estimatedDurationMinutes() <= 0) {
            throw new BusinessException("estimatedDurationMinutes must be positive");
        }
        Location origin = location(command.originId());
        Location destination = location(command.destinationId());
        return new Route(id, origin, destination, command.estimatedDurationMinutes(), status);
    }

    private Location location(Long id) {
        return locations.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Location not found with id: " + id));
    }

    private void requireUnique(Route route, Long excludedId) {
        if (routes.existsByEndpoints(route.origin().id(), route.destination().id(), excludedId)) {
            throw new DuplicateRouteException();
        }
    }

    private void requireOptionalPositive(Long id, String field) {
        if (id != null && id <= 0) throw new BusinessException(field + " must be a positive number");
    }
}
