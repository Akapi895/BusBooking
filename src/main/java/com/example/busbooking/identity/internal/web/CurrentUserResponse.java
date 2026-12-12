package com.example.busbooking.identity.internal.web;

import com.example.busbooking.identity.internal.domain.RoleName;



public record CurrentUserResponse(Long id, String fullName, String email, String phone,
                         RoleName role, boolean emailVerified, boolean twoFactorEnabled) { }
