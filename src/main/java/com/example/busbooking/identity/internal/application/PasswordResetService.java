package com.example.busbooking.identity.internal.application;

import com.example.busbooking.identity.internal.domain.InvalidVerificationCodeException;
import com.example.busbooking.identity.internal.port.EmailVerificationRepository.ResendResult;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.PasswordResetRepository;
import com.example.busbooking.identity.internal.port.VerificationCodeProvider;
import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.notification.api.SecurityAlert;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.transaction.support.TransactionOperations;
import java.time.Clock;
import java.time.Instant;

public class PasswordResetService {
    private final PasswordResetRepository repository;
    private final VerificationCodeProvider codes;
    private final NotificationCommands notifications;
    private final PasswordHasher passwords;
    private final Clock clock;
    private final TransactionOperations transactions;
    private final AuditRecorder audit;

    public PasswordResetService(PasswordResetRepository repository, VerificationCodeProvider codes,
                                NotificationCommands notifications, PasswordHasher passwords, Clock clock,
                                AuditRecorder audit, TransactionOperations transactions) {
        this.transactions = transactions;
        this.audit = audit;
        this.repository = repository;
        this.codes = codes;
        this.notifications = notifications;
        this.passwords = passwords;
        this.clock = clock;
    }

    /** The challenge and its email request commit together; the email is sent after commit. */
    @Transactional
    public void request(String rawEmail) {
        String email = AuthInputPolicy.email(rawEmail);
        String code = codes.generate();
        Instant now = clock.instant();
        Instant expiresAt = now.plus(EmailVerificationService.CODE_TTL);
        var reissue = repository.issue(email, codes.digest(email, code), now, expiresAt,
                EmailVerificationService.RESEND_COOLDOWN);
        // The account cooldown suppresses delivery only. HTTP throttling is applied per IP.
        if (reissue.result() == ResendResult.REPLACED) {
            notifications.enqueue(NotificationRequest.passwordReset(reissue.userId(), email, code, expiresAt));
        }
        // Unknown and inactive accounts get the same response. Unverified accounts get a code too.
    }

    /** A wrong code still commits its attempt count and audit event before the request fails. */
    public void reset(String rawEmail, String code, String newPassword) {
        String account = AccountRef.of(rawEmail);
        if (code == null || !code.matches(EmailVerificationService.CODE_PATTERN)) {
            audit.recordOutcome(AuditEvent.denied("auth.password_reset", "account", account).with("reason", "invalid_code"));
            throw new InvalidVerificationCodeException();
        }
        String email = AuthInputPolicy.email(rawEmail);
        AuthInputPolicy.registrationPassword(newPassword);
        String digest = codes.digest(email, code);
        String hash = passwords.hash(newPassword);
        boolean changed = transactions.execute(status -> {
            boolean accepted = repository.reset(email, digest, hash, clock, EmailVerificationService.MAX_ATTEMPTS);
            audit.record(accepted ? AuditEvent.succeeded("auth.password_reset", "account", account)
                    : AuditEvent.denied("auth.password_reset", "account", account).with("reason", "invalid_code"));
            // The alert is queued only with the committed reset.
            if (accepted) {
                notifications.enqueue(NotificationRequest.securityAlert(email, SecurityAlert.PASSWORD_RESET,
                        clock.instant()));
            }
            return accepted;
        });
        if (!changed) throw new InvalidVerificationCodeException();
    }
}
