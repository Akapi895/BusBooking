package com.example.busbooking.discovery.internal.application;

import com.example.busbooking.catalogue.api.read.CatalogueQueries;
import com.example.busbooking.catalogue.api.read.RouteSummary;
import com.example.busbooking.catalogue.api.read.VehicleSummary;
import com.example.busbooking.reservation.api.read.TripReadQueries;
import com.example.busbooking.reservation.api.read.BookingTripViews;
import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.discovery.api.TripView;
import com.example.busbooking.discovery.api.TripViews;
import com.example.busbooking.platform.api.PageResult;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Public search and detail. Composes Reservation and Catalogue read contracts with no per-trip lookups: matching
 * route IDs, one page of trips with exact totals, then route and vehicle details in batch.
 */
@Service
public class TripDiscovery implements TripViews, BookingTripViews {
    private final TripReadQueries trips;
    private final CatalogueQueries catalogue;

    public TripDiscovery(TripReadQueries trips, CatalogueQueries catalogue) {
        this.trips = trips;
        this.catalogue = catalogue;
    }

    public PageResult<TripView> search(Long originId, Long destinationId, LocalDate departureDate,
                                       int page, int size) {
        List<Long> routeIds = originId == null && destinationId == null ? null
                : catalogue.routeIdsBetween(originId, destinationId);
        if (routeIds != null && routeIds.isEmpty()) return new PageResult<>(List.of(), page, size, 0);
        var found = trips.searchBookable(routeIds, departureDate, page, size);
        return new PageResult<>(describe(found.items()), page, size, found.totalElements());
    }

    public TripView detail(long tripId) {
        return describe(trips.findTrip(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + tripId)));
    }

    @Override
    public Map<Long, BookingTripSummary> summaries(Collection<Long> tripIds) {
        if (tripIds.isEmpty()) return Map.of();
        var found = trips.findTrips(tripIds);
        if (found.isEmpty()) return Map.of();
        var details = detailsFor(found);
        var result = HashMap.<Long, BookingTripSummary>newHashMap(found.size());
        for (var trip : found) {
            var route = details.routes().get(trip.routeId());
            var vehicle = details.vehicles().get(trip.vehicleId());
            result.put(trip.id(), new BookingTripSummary(
                    route == null ? null : route.origin(), route == null ? null : route.destination(),
                    trip.departureTime(), vehicle == null ? null : vehicle.operatorName()));
        }
        return result;
    }

    @Override
    public List<TripView> describe(List<TripSnapshot> snapshots) {
        if (snapshots.isEmpty()) return List.of();
        var details = detailsFor(snapshots);
        return snapshots.stream().map(trip -> view(trip, details.routes().get(trip.routeId()),
                details.vehicles().get(trip.vehicleId()))).toList();
    }

    private record Details(Map<Long, RouteSummary> routes, Map<Long, VehicleSummary> vehicles) { }

    private Details detailsFor(List<TripSnapshot> snapshots) {
        return new Details(
                catalogue.routeSummaries(snapshots.stream().map(TripSnapshot::routeId).toList()),
                catalogue.vehicleSummaries(snapshots.stream().map(TripSnapshot::vehicleId).toList()));
    }

    private static TripView view(TripSnapshot trip, RouteSummary route, VehicleSummary vehicle) {
        return new TripView(
                trip.id(), trip.routeId(), trip.vehicleId(),
                route == null ? null : new TripView.RouteDetails(route.origin(), route.destination(),
                        route.estimatedDurationMinutes()),
                vehicle == null ? null : new TripView.VehicleDetails(vehicle.vehicleType(), vehicle.seatCapacity(),
                        vehicle.operatorName()),
                route == null ? null : route.origin(),
                route == null ? null : route.destination(),
                vehicle == null ? null : vehicle.vehicleType(),
                vehicle == null ? null : vehicle.operatorName(),
                trip.departureTime(), trip.arrivalTime(), trip.price(), trip.availableSeats(), trip.status());
    }
}
