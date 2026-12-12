package com.example.busbooking.catalogue.api.read;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Batch, read-only lookups so callers compose catalogue data without N+1 queries. */
public interface CatalogueQueries {
    /** IDs of routes matching the optional endpoints, in any status; {@code null} filters match everything. */
    List<Long> routeIdsBetween(Long originId, Long destinationId);

    Map<Long, RouteSummary> routeSummaries(Collection<Long> routeIds);

    Map<Long, VehicleSummary> vehicleSummaries(Collection<Long> vehicleIds);
}
