package com.example.busbooking.catalogue.internal.port;

import com.example.busbooking.catalogue.internal.domain.Vehicle;
import com.example.busbooking.catalogue.internal.domain.VehicleStatus;
import java.util.List;
import java.util.Optional;

public interface VehicleRepository {
    List<Vehicle> search(String query, Long operatorId, VehicleStatus status);
    Optional<Vehicle> findById(Long id);
    Optional<Vehicle> findByIdForUpdate(Long id);
    boolean existsByLicensePlate(String licensePlate, Long excludedId);
    List<Vehicle> findAllById(java.util.Collection<Long> ids);
    List<Long> idsOfOperator(Long operatorId);
    Vehicle save(Vehicle vehicle);
}
