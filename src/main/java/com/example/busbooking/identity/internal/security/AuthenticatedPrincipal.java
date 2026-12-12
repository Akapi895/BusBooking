package com.example.busbooking.identity.internal.security;

import com.example.busbooking.identity.internal.domain.RoleName;
import java.security.Principal;

public record AuthenticatedPrincipal(Long userId, String email, RoleName role,
                                     int tokenVersion, boolean twoFactorEnabled)
        implements Principal, com.example.busbooking.platform.api.Actor {
    static final String ADMIN_WITH_2FA = "ADMIN_WITH_2FA";

    @Override
    public boolean isAdmin() { return role == RoleName.ADMIN && twoFactorEnabled; }

    @Override
    public String getName() { return userId.toString(); }
}
