package com.example.busbooking.catalogue.internal.persistence;

import com.example.busbooking.catalogue.internal.domain.OperatorSummary;
import com.example.busbooking.catalogue.internal.domain.Vehicle;
import com.example.busbooking.catalogue.internal.domain.VehicleStatus;
import org.springframework.stereotype.Component;

@Component
public class VehiclePersistenceMapper {
    public Vehicle toDomain(VehicleEntity entity) {
        return new Vehicle(entity.getId(),
                new OperatorSummary(entity.getOperator().getId(), entity.getOperator().getName()),
                entity.getLicensePlate(), entity.getVehicleType(), entity.getSeatCapacity(),
                VehicleStatus.valueOf(entity.getStatus()), entity.getCreatedAt());
    }
}
