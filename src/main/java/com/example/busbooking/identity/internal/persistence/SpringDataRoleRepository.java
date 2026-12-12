package com.example.busbooking.identity.internal.persistence;

import com.example.busbooking.identity.internal.domain.RoleName;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SpringDataRoleRepository extends JpaRepository<RoleEntity, Long> {
    Optional<RoleEntity> findByName(RoleName name);
}
