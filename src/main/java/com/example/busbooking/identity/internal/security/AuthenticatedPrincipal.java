package com.example.busbooking.identity.internal.security;

import com.example.busbooking.identity.internal.domain.RoleName;
import java.security.Principal;

public record AuthenticatedPrincipal(Long userId, String email, RoleName role)
        implements Principal, com.example.busbooking.platform.api.Actor {
    @Override
    public boolean isAdmin() { return role == RoleName.ADMIN; }

    @Override
    public String getName() { return userId.toString(); }
}
