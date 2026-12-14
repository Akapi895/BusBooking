package com.example.busbooking.reservation.internal.persistence;

import com.example.busbooking.reservation.internal.trip.Trip;
import org.springframework.stereotype.Component;

@Component
public class TripPersistenceMapper {
    public Trip toDomain(TripEntity entity) {
        if (entity == null) return null;
        return new Trip(entity.getId(), entity.getRouteId(), entity.getVehicleId(), entity.getDepartureTime(),
                entity.getArrivalTime(), entity.getPrice(), entity.getAvailableSeats(), entity.getSeatCapacity(),
                entity.getStatus());
    }
}
