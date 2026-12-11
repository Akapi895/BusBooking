package com.example.busbooking.business.service;

import com.example.busbooking.business.command.RegisterCommand;
import com.example.busbooking.business.port.repository.*;
import com.example.busbooking.business.port.security.PasswordHasher;
import com.example.busbooking.domain.enums.*;
import com.example.busbooking.domain.exception.*;
import com.example.busbooking.domain.model.User;

public class BootstrapAdminService {
    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordHasher passwords;
    private final EmailVerificationService verification;

    public BootstrapAdminService(UserRepository users, RoleRepository roles,
            PasswordHasher passwords, EmailVerificationService verification) {
        this.users = users; this.roles = roles; this.passwords = passwords; this.verification = verification;
    }

    public Result bootstrap(RegisterCommand command) {
        if (command == null) { throw new IllegalStateException("Admin provisioning configuration is required"); }
        String email = AuthInputPolicy.email(command.email());
        var existing = users.findByEmail(email);
        if (existing.isPresent()) { return existingAdmin(existing.get()); }
        String name = AuthInputPolicy.fullName(command.fullName());
        String phone = AuthInputPolicy.phone(command.phone());
        AuthInputPolicy.registrationPassword(command.password());
        var role = roles.findByName(RoleName.ADMIN)
                .orElseThrow(() -> new IllegalStateException("Required ADMIN role is missing"));
        User pending = new User(null, name, email, passwords.hash(command.password()), phone,
                role, UserStatus.ACTIVE, false, null, null);
        try {
            verification.register(pending);
            return Result.CREATED_VERIFICATION_SENT;
        } catch (DuplicateEmailException concurrentCreation) {
            return existingAdmin(users.findByEmail(email).orElseThrow(() ->
                    new IllegalStateException("Concurrent provisioning did not produce an account")));
        } catch (EmailDeliveryException unavailable) {
            // The account/challenge already committed. Keep the application usable for resend.
            return Result.CREATED_EMAIL_PENDING;
        }
    }

    private Result existingAdmin(User user) {
        if (user.getRole().getName() != RoleName.ADMIN) {
            throw new IllegalStateException("Provisioning cannot promote or reset an existing account");
        }
        return Result.ALREADY_PRESENT;
    }

    public enum Result { CREATED_VERIFICATION_SENT, ALREADY_PRESENT, CREATED_EMAIL_PENDING }
}
