package com.example.busbooking.identity.internal.port;

import com.example.busbooking.identity.internal.domain.Role;
import com.example.busbooking.identity.internal.domain.RoleName;
import java.util.Optional;

public interface RoleRepository {
    Optional<Role> findByName(RoleName name);
}
