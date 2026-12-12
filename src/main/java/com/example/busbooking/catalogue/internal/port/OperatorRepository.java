package com.example.busbooking.catalogue.internal.port;

import com.example.busbooking.catalogue.internal.domain.Operator;
import com.example.busbooking.catalogue.internal.domain.OperatorStatus;
import java.util.List;
import java.util.Optional;

public interface OperatorRepository {
    List<Operator> search(String query, OperatorStatus status);
    Optional<Operator> findByIdForUpdate(Long id);
    boolean existsByName(String name, Long excludedId);
    boolean existsByEmail(String email, Long excludedId);
    /** Whether the operator still has ACTIVE or MAINTENANCE vehicles. */
    boolean hasOperationalVehicles(Long id);
    Operator save(Operator operator);
}
