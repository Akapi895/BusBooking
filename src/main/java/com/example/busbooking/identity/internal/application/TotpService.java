package com.example.busbooking.identity.internal.application;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.notification.api.SecurityAlert;
import org.springframework.transaction.annotation.Transactional;

import com.example.busbooking.platform.api.BusinessException;
import com.example.busbooking.platform.api.ForbiddenOperationException;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.domain.InvalidVerificationCodeException;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.RefreshTokenRepository;
import com.example.busbooking.identity.internal.domain.RoleName;
import com.example.busbooking.identity.internal.port.TotpProvider;
import com.example.busbooking.identity.internal.port.TotpRepository;
import com.example.busbooking.identity.internal.domain.TotpRequiredException;
import com.example.busbooking.identity.internal.domain.User;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.domain.UserStatus;
import org.springframework.transaction.support.TransactionOperations;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

public class TotpService {
    private static final Duration SETUP_WINDOW = Duration.ofMinutes(10);
    /** Consecutive wrong codes that lock TOTP login for {@link #LOGIN_LOCKOUT}. */
    static final int MAX_LOGIN_FAILURES = 5;
    static final Duration LOGIN_LOCKOUT = Duration.ofHours(1);

    /** Result of the second factor at login. Only {@link #PASSED} lets the login continue. */
    public enum LoginFactor {
        /** No active factor, or a fresh valid code. */
        PASSED,
        /** Wrong or replayed code; the failure was counted. */
        REJECTED,
        /** Wrong or replayed code that reached the limit and locked TOTP logins. */
        LOCKED_OUT,
        /** TOTP logins are locked; the code was not checked. */
        LOCKED
    }

    public record SetupResult(String secret, String otpauthUri) {
        @Override
        public String toString() { return "SetupResult[REDACTED]"; }
    }

    public record Status(boolean enabled, boolean setupPending) { }

    private final UserRepository users;
    private final TotpRepository repository;
    private final TotpProvider provider;
    private final PasswordHasher passwords;
    private final Clock clock;
    private final TransactionOperations transactions;
    private final AuditRecorder audit;
    private final RefreshTokenRepository refreshTokens;
    private final NotificationCommands notifications;

    public TotpService(UserRepository users, TotpRepository repository, TotpProvider provider,
                       PasswordHasher passwords, Clock clock, AuditRecorder audit, RefreshTokenRepository refreshTokens,
                       NotificationCommands notifications, TransactionOperations transactions) {
        this.transactions = transactions;
        this.audit = audit;
        this.notifications = notifications;
        this.refreshTokens = refreshTokens;
        this.users = users;
        this.repository = repository;
        this.provider = provider;
        this.passwords = passwords;
        this.clock = clock;
    }

    public SetupResult setup(Long userId, int tokenVersion, String currentPassword, String currentCode,
                             String setupCode) {
        if (userId == null || userId <= 0) throw new InvalidCredentialsException();
        User checked = validateAdmin(users.findById(userId).orElseThrow(InvalidCredentialsException::new), tokenVersion);
        requirePassword(checked, currentPassword);
        return transactions.execute(status -> {
            // Revalidate the account under lock after the CPU-only password check.
            User admin = requireAdmin(userId, tokenVersion);
            if (!Objects.equals(admin.getPasswordHash(), checked.getPasswordHash())) {
                throw new InvalidCredentialsException();
            }
            return beginEnrollment(admin, currentCode, setupCode);
        });
    }

    private SetupResult beginEnrollment(User admin, String currentCode, String setupCode) {
        Long userId = admin.getId();
        var state = repository.findByUserId(userId).orElseThrow(InvalidCredentialsException::new);
        byte[] active = state.activeSecret();
        Long authorizedStep = null;
        if (active != null) {
            authorizedStep = currentStep(userId, active, currentCode);
        } else {
            requireSetupCode(userId, state, setupCode);
        }
        String secret = provider.generateSecret();
        if (!repository.savePendingSecret(userId, active, authorizedStep, provider.encryptSecret(userId, secret),
                clock.instant().plus(SETUP_WINDOW))) {
            throw new InvalidVerificationCodeException();
        }
        audit.record(AuditEvent.succeeded("auth.totp_setup", "user", userId).by(userId)
                .with("replacing_active", active != null));
        return new SetupResult(secret, provider.provisioningUri(admin.getEmail(), secret));
    }

    @Transactional
    public void enable(Long userId, int tokenVersion, String code) {
        User admin = requireAdmin(userId, tokenVersion);
        var now = clock.instant();
        var state = repository.findByUserId(userId)
                .filter(s -> s.pendingSecret() != null && now.isBefore(s.pendingExpiresAt()))
                .orElseThrow(() -> new BusinessException("2FA setup is missing or has expired"));
        String secret = provider.decryptSecret(userId, state.pendingSecret());
        long matchedStep = provider.verifyCode(secret, code, now)
                .orElseThrow(InvalidVerificationCodeException::new);
        if (!repository.enable(userId, state.pendingSecret(), matchedStep, clock.instant())) {
            throw new InvalidVerificationCodeException();
        }
        // The users trigger increments the token version in the same update that activates the factor.
        refreshTokens.revokeAllForUser(userId, now);
        audit.record(AuditEvent.succeeded("auth.totp_enabled", "user", userId).by(userId));
        notifications.enqueue(NotificationRequest.securityAlert(admin.getEmail(), SecurityAlert.TOTP_ENABLED, now));
    }

    /** An expired enrollment is not pending: it can no longer be confirmed. */
    @Transactional(readOnly = true)
    public Status status(Long userId, int tokenVersion) {
        validateAdmin(users.findById(userId).orElseThrow(InvalidCredentialsException::new), tokenVersion);
        var now = clock.instant();
        return repository.findByUserId(userId)
                .map(s -> new Status(s.activeSecret() != null,
                        s.pendingSecret() != null && now.isBefore(s.pendingExpiresAt())))
                .orElse(new Status(false, false));
    }

    /**
     * The caller must hold the account row lock. A failed attempt is written here, so the caller must commit it
     * before failing the request.
     */
    public LoginFactor verifyLogin(Long userId, String code) {
        var state = repository.findByUserId(userId).filter(s -> s.activeSecret() != null);
        if (state.isEmpty()) return LoginFactor.PASSED;
        if (code == null || code.isBlank()) throw new TotpRequiredException();
        var now = clock.instant();
        Instant lockedUntil = state.get().lockedUntil();
        if (lockedUntil != null && now.isBefore(lockedUntil)) return LoginFactor.LOCKED;
        byte[] active = state.get().activeSecret();
        var matched = provider.verifyCode(provider.decryptSecret(userId, active), code, now);
        if (matched.isPresent() && repository.recordUsedStep(userId, active, matched.getAsLong())) {
            return LoginFactor.PASSED;
        }
        if (!repository.recordFailedAttempt(userId, MAX_LOGIN_FAILURES, now.plus(LOGIN_LOCKOUT))) {
            return LoginFactor.REJECTED;
        }
        users.findById(userId).ifPresent(user -> notifications.enqueue(
                NotificationRequest.securityAlert(user.getEmail(), SecurityAlert.TOTP_LOCKED, now)));
        return LoginFactor.LOCKED_OUT;
    }

    private void requirePassword(User user, String currentPassword) {
        if (currentPassword == null || !passwords.matches(currentPassword, user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
    }

    /**
     * The first factor needs the code issued with the ADMIN role (deploy/admin-account.sql): a password, or the
     * mailbox that can reset it, must not be enough to bind an authenticator.
     */
    private void requireSetupCode(Long userId, TotpRepository.TotpState state, String setupCode) {
        boolean valid = setupCode != null && state.setupCodeHash() != null
                && clock.instant().isBefore(state.setupCodeExpiresAt())
                && MessageDigest.isEqual(sha256(setupCode.toUpperCase(Locale.ROOT)).getBytes(StandardCharsets.US_ASCII),
                        state.setupCodeHash().getBytes(StandardCharsets.US_ASCII));
        if (!valid) {
            audit.recordOutcome(AuditEvent.denied("auth.totp_setup", "user", userId).by(userId)
                    .with("reason", "setup_code"));
            throw new InvalidVerificationCodeException();
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private long currentStep(Long userId, byte[] active, String code) {
        return provider.verifyCode(provider.decryptSecret(userId, active), code, clock.instant())
                .orElseThrow(InvalidVerificationCodeException::new);
    }

    private User requireAdmin(Long userId, int tokenVersion) {
        if (userId == null || userId <= 0) { throw new InvalidCredentialsException(); }
        return validateAdmin(users.lockForUpdate(userId).orElseThrow(InvalidCredentialsException::new), tokenVersion);
    }

    private User validateAdmin(User user, int tokenVersion) {
        if (user.getStatus() != UserStatus.ACTIVE || !user.isEmailVerified() || user.getRole() == null
                || user.getTokenVersion() != tokenVersion) {
            throw new InvalidCredentialsException();
        }
        RoleName role = user.getRole().getName();
        if (role != RoleName.ADMIN) {
            throw new ForbiddenOperationException("2FA is restricted to ADMIN accounts");
        }
        return user;
    }
}
