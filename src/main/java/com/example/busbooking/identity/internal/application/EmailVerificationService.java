package com.example.busbooking.identity.internal.application;

import com.example.busbooking.identity.internal.domain.InvalidVerificationCodeException;
import com.example.busbooking.platform.api.SecurityLog;
import com.example.busbooking.identity.internal.domain.User;
import com.example.busbooking.identity.internal.port.EmailVerificationRepository;
import com.example.busbooking.identity.internal.port.EmailVerificationRepository.ResendResult;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.VerificationCodeProvider;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Identity owns the verification challenge (email_verifications); Notification only delivers the code.
 * The challenge and its email request are written in one transaction, so neither exists without the other.
 */
public class EmailVerificationService {
    public static final Duration CODE_TTL = Duration.ofMinutes(10);
    /** Email codes (verification and password reset). TOTP codes stay at six digits. */
    public static final String CODE_PATTERN = "[0-9]{8}";
    public static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    public static final int MAX_ATTEMPTS = 5;

    private final EmailVerificationRepository repository;
    private final VerificationCodeProvider codes;
    private final NotificationCommands notifications;
    private final Clock clock;
    private final PasswordHasher passwords;

    public EmailVerificationService(EmailVerificationRepository repository, VerificationCodeProvider codes,
                                    NotificationCommands notifications, Clock clock, PasswordHasher passwords) {
        this.passwords = passwords;
        this.repository = repository;
        this.codes = codes;
        this.notifications = notifications;
        this.clock = clock;
    }

    @Transactional
    public User register(User pendingUser) {
        String code = codes.generate();
        Instant now = clock.instant();
        Instant expiresAt = now.plus(CODE_TTL);
        User saved = repository.createPending(pendingUser, codes.digest(pendingUser.getEmail(), code), now, expiresAt);
        notifications.enqueue(NotificationRequest.verifyEmail(saved.getId(), saved.getEmail(), code, expiresAt));
        return saved;
    }

    @Transactional
    public void notifyExistingAccount(String email) {
        notifications.enqueue(NotificationRequest.registrationNotice(email));
    }

    /**
     * Activation needs the mailed code and the password chosen at registration. The code alone proves only the
     * mailbox: someone else may have registered that address first, with a password they know.
     * BCrypt runs before the repository transaction, so no database connection is held meanwhile. The password of
     * an unverified account can only change through a password reset, which also verifies it.
     */
    public void verify(VerifyEmailCommand command) {
        if (command == null || command.code() == null || !command.code().matches(CODE_PATTERN)) {
            throw new InvalidVerificationCodeException();
        }
        String email = AuthInputPolicy.email(command.email());
        // Unknown accounts do the same BCrypt work (dummy hash).
        boolean passwordMatched = passwords.matches(command.password(), repository.passwordHash(email).orElse(null));
        // Repository returns an outcome so incorrect-attempt increments commit before throwing.
        if (!repository.verify(email, codes.digest(email, command.code()), passwordMatched, clock, MAX_ATTEMPTS)) {
            SecurityLog.denied("auth.verify_email_rejected");
            throw new InvalidVerificationCodeException();
        }
    }

    @Transactional
    public void resend(String rawEmail) {
        String email = AuthInputPolicy.email(rawEmail);
        Instant now = clock.instant();
        String code = codes.generate();
        Instant expiresAt = now.plus(CODE_TTL);
        var reissue = repository.replace(email, codes.digest(email, code), now, expiresAt, RESEND_COOLDOWN);
        // A cooldown hit looks like success too, so the response does not reveal a pending account.
        if (reissue.result() == ResendResult.REPLACED) {
            // Supersedes the earlier, undelivered code email for this account.
            notifications.enqueue(NotificationRequest.verifyEmail(reissue.userId(), email, code, expiresAt));
        }
        // Unknown/verified/inactive accounts receive the same successful outward response.
    }
}
