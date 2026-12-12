package com.example.busbooking.catalogue.internal.persistence;

import com.example.busbooking.catalogue.internal.domain.Location;
import com.example.busbooking.catalogue.internal.domain.Route;
import com.example.busbooking.catalogue.internal.domain.RouteStatus;
import org.springframework.stereotype.Component;

@Component
public class RoutePersistenceMapper {
    public Route toDomain(RouteEntity entity) {
        return new Route(entity.getId(),
                new Location(entity.getOrigin().getId(), entity.getOrigin().getName(),
                        entity.getOrigin().getProvince(), entity.getOrigin().getAddress()),
                new Location(entity.getDestination().getId(), entity.getDestination().getName(),
                        entity.getDestination().getProvince(), entity.getDestination().getAddress()),
                entity.getEstimatedDurationMinutes(), RouteStatus.valueOf(entity.getStatus()));
    }
}
