package com.example.busbooking.identity.internal.application;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.notification.api.SecurityAlert;
import org.springframework.transaction.support.TransactionOperations;

import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.domain.User;
import com.example.busbooking.identity.internal.domain.UserStatus;
import java.time.Clock;
import java.util.Objects;

public class UserService {
    private final UserRepository users;
    private final PasswordHasher passwords;
    private final AuditRecorder audit;
    private final TransactionOperations transactions;
    private final NotificationCommands notifications;
    private final Clock clock;

    public UserService(UserRepository users, PasswordHasher passwords, AuditRecorder audit,
                       TransactionOperations transactions, NotificationCommands notifications, Clock clock) {
        this.users = users; this.passwords = passwords; this.audit = audit; this.transactions = transactions;
        this.notifications = notifications; this.clock = clock;
    }

    public AuthenticatedUser getProfile(Long userId) {
        return AuthenticatedUser.from(activeUser(userId));
    }

    private User activeUser(Long userId) {
        if (userId == null || userId <= 0) { throw new InvalidCredentialsException(); }
        var user = users.findById(userId).orElseThrow(InvalidCredentialsException::new);
        if (user.getStatus() != UserStatus.ACTIVE || !user.isEmailVerified()
                || user.getRole() == null || user.getRole().getName() == null) {
            throw new InvalidCredentialsException();
        }
        return user;
    }

    public AuthenticatedUser updateProfile(Long userId, UpdateProfileCommand command) {
        if (command == null) { throw new InvalidAuthInputException("request", "Profile data is required"); }
        String name = AuthInputPolicy.fullName(command.fullName());
        String phone = AuthInputPolicy.phone(command.phone());
        getProfile(userId);
        return users.updateProfile(userId, name, phone).map(AuthenticatedUser::from)
                .orElseThrow(InvalidCredentialsException::new);
    }

    /**
     * Changes the password and logs out every existing session, including the caller's. Both BCrypt calls run
     * before the transaction; the transaction locks the account and stores the new hash only if the password and
     * token version are still the ones just checked, so of two concurrent changes exactly one succeeds.
     */
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        AuthInputPolicy.registrationPassword(newPassword);
        User checked = activeUser(userId);
        if (currentPassword == null || !passwords.matches(currentPassword, checked.getPasswordHash())) {
            throw new InvalidAuthInputException("currentPassword", "Current password is incorrect");
        }
        if (newPassword.equals(currentPassword)) {
            throw new InvalidAuthInputException("newPassword", "New password must differ from the current password");
        }
        String newHash = passwords.hash(newPassword);
        transactions.executeWithoutResult(status -> {
            User current = users.lockForUpdate(userId).orElseThrow(InvalidCredentialsException::new);
            if (current.getTokenVersion() != checked.getTokenVersion()
                    || !Objects.equals(current.getPasswordHash(), checked.getPasswordHash())) {
                // Changed or revoked meanwhile: the caller's session is no longer valid either.
                throw new InvalidCredentialsException();
            }
            if (!users.changePassword(userId, newHash)) { throw new InvalidCredentialsException(); }
            audit.record(AuditEvent.succeeded("auth.password_changed", "user", userId).by(userId));
            notifications.enqueue(NotificationRequest.securityAlert(current.getEmail(), SecurityAlert.PASSWORD_CHANGED,
                    clock.instant()));
        });
    }
}
