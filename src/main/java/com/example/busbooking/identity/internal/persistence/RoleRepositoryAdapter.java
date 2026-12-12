package com.example.busbooking.identity.internal.persistence;

import com.example.busbooking.identity.internal.domain.Role;
import com.example.busbooking.identity.internal.domain.RoleName;
import com.example.busbooking.identity.internal.port.RoleRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.Optional;

@Component
@Transactional(readOnly = true)
public class RoleRepositoryAdapter implements RoleRepository {
    private final SpringDataRoleRepository repository;
    private final RolePersistenceMapper mapper;

    public RoleRepositoryAdapter(SpringDataRoleRepository repository, RolePersistenceMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override
    public Optional<Role> findByName(RoleName name) {
        return repository.findByName(name).map(mapper::toDomain);
    }
}
