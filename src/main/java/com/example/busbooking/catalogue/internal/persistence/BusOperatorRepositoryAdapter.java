package com.example.busbooking.catalogue.internal.persistence;

import com.example.busbooking.platform.api.ConstraintViolations;
import com.example.busbooking.catalogue.internal.domain.DuplicateOperatorException;
import com.example.busbooking.catalogue.internal.domain.Operator;
import com.example.busbooking.catalogue.internal.port.OperatorRepository;
import com.example.busbooking.catalogue.internal.domain.OperatorStatus;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Optional;

@Component
public class BusOperatorRepositoryAdapter implements OperatorRepository {
    private final SpringDataBusOperatorRepository repository;
    private final OperatorPersistenceMapper mapper;

    public BusOperatorRepositoryAdapter(SpringDataBusOperatorRepository repository,
                                        OperatorPersistenceMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override
    public List<Operator> search(String query, OperatorStatus status) {
        return repository.search(query, status == null ? "" : status.name()).stream()
                .map(mapper::toDomain).toList();
    }

    @Override
    public Optional<Operator> findByIdForUpdate(Long id) {
        return repository.findByIdForUpdate(id).map(mapper::toDomain);
    }

    @Override
    public boolean existsByName(String name, Long excludedId) {
        return excludedId == null ? repository.existsByNameIgnoreCase(name)
                : repository.existsNameExcluding(name, excludedId);
    }

    @Override
    public boolean existsByEmail(String email, Long excludedId) {
        return excludedId == null ? repository.existsByEmail(email)
                : repository.existsEmailExcluding(email, excludedId);
    }

    @Override
    public boolean hasOperationalVehicles(Long id) {
        return repository.hasOperationalVehicles(id);
    }

    @Override
    public Operator save(Operator operator) {
        OperatorEntity entity = operator.id() == null
                ? new OperatorEntity(operator.name(), operator.address(), operator.phone(), operator.email(), operator.status())
                : repository.findById(operator.id()).orElseThrow(() ->
                        new ResourceNotFoundException("Operator not found with id: " + operator.id()));
        entity.updateDetails(operator.name(), operator.address(), operator.phone(), operator.email(), operator.status());
        try {
            return mapper.toDomain(repository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException error) {
            if (ConstraintViolations.violates(error,
                    "uk_bus_operators_normalized_name", "uk_bus_operators_normalized_email")) {
                throw new DuplicateOperatorException();
            }
            throw error;
        }
    }
}
