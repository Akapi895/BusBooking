package com.example.busbooking.catalogue.internal.persistence;

import com.example.busbooking.catalogue.internal.domain.Location;
import org.springframework.stereotype.Component;

@Component
public class LocationPersistenceMapper {
    public Location toDomain(LocationEntity entity) {
        return new Location(entity.getId(), entity.getName(), entity.getProvince(), entity.getAddress());
    }
}
