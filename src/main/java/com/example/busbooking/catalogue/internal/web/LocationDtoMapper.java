package com.example.busbooking.catalogue.internal.web;

import com.example.busbooking.catalogue.internal.domain.Location;
import org.springframework.stereotype.Component;

@Component
public class LocationDtoMapper {
    public LocationResponse toResponse(Location location) {
        return new LocationResponse(location.id(), location.name(), location.province(), location.address());
    }
}
