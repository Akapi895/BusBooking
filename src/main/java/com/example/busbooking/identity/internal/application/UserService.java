package com.example.busbooking.identity.internal.application;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import org.springframework.transaction.annotation.Transactional;

import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.domain.UserStatus;



public class UserService {
    private final UserRepository users;
    private final PasswordHasher passwords;
    private final AuditRecorder audit;
    public UserService(UserRepository users, PasswordHasher passwords, AuditRecorder audit) {
        this.users = users; this.passwords = passwords; this.audit = audit;
    }

    public AuthenticatedUser getProfile(Long userId) {
        if (userId == null || userId <= 0) { throw new InvalidCredentialsException(); }
        var user = users.findById(userId).orElseThrow(InvalidCredentialsException::new);
        if (user.getStatus() != UserStatus.ACTIVE || !user.isEmailVerified()
                || user.getRole() == null || user.getRole().getName() == null) {
            throw new InvalidCredentialsException();
        }
        return AuthenticatedUser.from(user);
    }

    public AuthenticatedUser updateProfile(Long userId, UpdateProfileCommand command) {
        if (command == null) { throw new InvalidAuthInputException("request", "Profile data is required"); }
        String name = AuthInputPolicy.fullName(command.fullName());
        String phone = AuthInputPolicy.phone(command.phone());
        getProfile(userId);
        return users.updateProfile(userId, name, phone).map(AuthenticatedUser::from)
                .orElseThrow(InvalidCredentialsException::new);
    }

    /** Changes the password and logs out every existing session, including the caller's. */
    @Transactional
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        AuthInputPolicy.registrationPassword(newPassword);
        getProfile(userId);
        var user = users.findById(userId).orElseThrow(InvalidCredentialsException::new);
        if (currentPassword == null || !passwords.matches(currentPassword, user.getPasswordHash())) {
            throw new InvalidAuthInputException("currentPassword", "Current password is incorrect");
        }
        if (newPassword.equals(currentPassword)) {
            throw new InvalidAuthInputException("newPassword", "New password must differ from the current password");
        }
        if (!users.changePassword(userId, passwords.hash(newPassword))) { throw new InvalidCredentialsException(); }
        audit.record(AuditEvent.succeeded("auth.password_changed", "user", userId).by(userId));
    }
}
