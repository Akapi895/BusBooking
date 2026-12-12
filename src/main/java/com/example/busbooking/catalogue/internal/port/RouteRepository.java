package com.example.busbooking.catalogue.internal.port;

import com.example.busbooking.catalogue.internal.domain.Route;
import com.example.busbooking.catalogue.internal.domain.RouteStatus;
import java.util.List;
import java.util.Optional;

public interface RouteRepository {
    List<Route> search(Long originId, Long destinationId, RouteStatus status);
    Optional<Route> findById(Long id);
    Optional<Route> findByIdForUpdate(Long id);
    boolean existsByEndpoints(Long originId, Long destinationId, Long excludedId);
    List<Route> findAllById(java.util.Collection<Long> ids);
    List<Long> idsBetween(Long originId, Long destinationId);
    Route save(Route route);
}
