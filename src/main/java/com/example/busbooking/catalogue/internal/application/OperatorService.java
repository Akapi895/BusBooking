package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.catalogue.internal.domain.DuplicateOperatorException;
import com.example.busbooking.catalogue.internal.domain.InvalidOperatorInputException;
import com.example.busbooking.catalogue.internal.domain.Operator;
import com.example.busbooking.catalogue.internal.domain.OperatorInUseException;
import com.example.busbooking.catalogue.internal.port.OperatorRepository;
import com.example.busbooking.catalogue.internal.domain.OperatorStatus;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import com.example.busbooking.catalogue.api.coordination.CatalogueUsageGuard;
import com.example.busbooking.catalogue.internal.port.VehicleRepository;
import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class OperatorService {
    private final OperatorRepository operators;
    private final VehicleRepository vehicles;
    private final CatalogueUsageGuard usage;
    private final AuditRecorder audit;
    private final CatalogueSnapshot snapshot;

    public OperatorService(OperatorRepository operators, VehicleRepository vehicles, CatalogueUsageGuard usage,
                           AuditRecorder audit, CatalogueSnapshot snapshot) {
        this.snapshot = snapshot;
        this.operators = operators;
        this.vehicles = vehicles;
        this.usage = usage;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Operator> search(String query, OperatorStatus status) {
        return operators.search(OperatorInputPolicy.query(query), status);
    }

    @Transactional
    public Operator create(SaveOperatorCommand command) {
        Operator operator = normalize(command, null, OperatorStatus.ACTIVE, null);
        requireUnique(operator, null);
        snapshot.invalidateAfterCommit();
        Operator saved = operators.save(operator);
        audit.record(AuditEvent.succeeded("operator.created", "operator", saved.id()));
        return saved;
    }

    @Transactional
    public Operator update(Long operatorId, SaveOperatorCommand command) {
        if (operatorId == null || operatorId <= 0) {
            throw new ResourceNotFoundException("Operator not found with id: " + operatorId);
        }
        Operator current = operators.findByIdForUpdate(operatorId)
                .orElseThrow(() -> new ResourceNotFoundException("Operator not found with id: " + operatorId));
        if (command == null || command.status() == null) {
            throw new InvalidOperatorInputException("status", "status is required");
        }
        Operator replacement = normalize(command, operatorId, command.status(), current.createdAt());
        requireUnique(replacement, operatorId);
        if (current.status() == OperatorStatus.ACTIVE && replacement.status() == OperatorStatus.INACTIVE
                && hasOperationalDependencies(operatorId)) {
            throw new OperatorInUseException();
        }
        snapshot.invalidateAfterCommit();
        Operator saved = operators.save(replacement);
        audit.record(AuditEvent.succeeded("operator.updated", "operator", operatorId).with("status", saved.status()));
        return saved;
    }

    // The operator row is locked, so no vehicle can move to it or be reactivated under it meanwhile.
    private boolean hasOperationalDependencies(Long operatorId) {
        return operators.hasOperationalVehicles(operatorId)
                || usage.anyOperationalTrips(vehicles.idsOfOperator(operatorId));
    }

    private void requireUnique(Operator operator, Long excludedId) {
        if (operators.existsByName(operator.name(), excludedId)
                || operators.existsByEmail(operator.email(), excludedId)) {
            throw new DuplicateOperatorException();
        }
    }

    private Operator normalize(SaveOperatorCommand command, Long id, OperatorStatus status,
                               java.time.LocalDateTime createdAt) {
        if (command == null) {
            throw new InvalidOperatorInputException("request", "Operator data is required");
        }
        return new Operator(id,
                OperatorInputPolicy.text(command.name(), "name", 150),
                OperatorInputPolicy.text(command.address(), "address", 255),
                OperatorInputPolicy.phone(command.phone()),
                OperatorInputPolicy.email(command.email()),
                status,
                createdAt);
    }
}
