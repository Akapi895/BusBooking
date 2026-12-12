package com.example.busbooking.identity.internal.application;

import com.example.busbooking.identity.internal.domain.TotpRequiredException;
import com.example.busbooking.identity.internal.domain.DuplicateEmailException;
import com.example.busbooking.identity.internal.domain.EmailNotVerifiedException;
import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.RefreshTokenRepository;
import com.example.busbooking.identity.internal.domain.RoleName;
import com.example.busbooking.identity.internal.port.RoleRepository;
import com.example.busbooking.identity.internal.port.TokenProvider;
import com.example.busbooking.identity.internal.domain.User;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.domain.UserStatus;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import org.springframework.scheduling.annotation.Scheduled;
import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

public class AuthService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordHasher passwords;
    private final TokenProvider tokens;
    private final EmailVerificationService verification;
    private final RefreshTokenRepository refreshTokens;
    private final TotpService totp;
    private final Clock clock;
    private final long refreshTtlSeconds;
    private final String dummyHash;
    private final AuditRecorder audit;
    private final TransactionOperations transactions;
    private static final AuditRecorder NOT_AUDITED = new AuditRecorder() {
        @Override public void record(AuditEvent event) { }
        @Override public void recordOutcome(AuditEvent event) { }
    };

    public AuthService(UserRepository users, RoleRepository roles, PasswordHasher passwords,
                       TokenProvider tokens, EmailVerificationService verification) {
        this(users, roles, passwords, tokens, verification, null, null, Clock.systemUTC(), 604_800L);
    }

    public AuthService(UserRepository users, RoleRepository roles, PasswordHasher passwords,
                       TokenProvider tokens, EmailVerificationService verification,
                       RefreshTokenRepository refreshTokens, Clock clock, long refreshTtlSeconds) {
        this(users, roles, passwords, tokens, verification, refreshTokens, null, clock, refreshTtlSeconds);
    }

    public AuthService(UserRepository users, RoleRepository roles, PasswordHasher passwords,
                       TokenProvider tokens, EmailVerificationService verification,
                       RefreshTokenRepository refreshTokens, TotpService totp, Clock clock, long refreshTtlSeconds) {
        this(users, roles, passwords, tokens, verification, refreshTokens, totp, clock, refreshTtlSeconds, NOT_AUDITED);
    }

    public AuthService(UserRepository users, RoleRepository roles, PasswordHasher passwords,
                       TokenProvider tokens, EmailVerificationService verification,
                       RefreshTokenRepository refreshTokens, TotpService totp, Clock clock, long refreshTtlSeconds,
                       AuditRecorder audit) {
        this(users, roles, passwords, tokens, verification, refreshTokens, totp, clock, refreshTtlSeconds, audit,
                TransactionOperations.withoutTransaction());
    }

    public AuthService(UserRepository users, RoleRepository roles, PasswordHasher passwords,
                       TokenProvider tokens, EmailVerificationService verification,
                       RefreshTokenRepository refreshTokens, TotpService totp, Clock clock, long refreshTtlSeconds,
                       AuditRecorder audit, TransactionOperations transactions) {
        this.audit = audit;
        this.transactions = transactions;
        this.users = users;
        this.roles = roles;
        this.passwords = passwords;
        this.tokens = tokens;
        this.verification = verification;
        this.refreshTokens = refreshTokens;
        this.totp = totp;
        this.clock = clock;
        this.refreshTtlSeconds = refreshTtlSeconds;
        this.dummyHash = passwords.hash("dummy-password-comparison-only");
    }

    public Optional<AuthenticatedUser> register(RegisterCommand command) {
        if (command == null) { throw new InvalidAuthInputException("request", "Registration data is required"); }
        String email = AuthInputPolicy.email(command.email());
        String name = AuthInputPolicy.fullName(command.fullName());
        String phone = AuthInputPolicy.phone(command.phone());
        AuthInputPolicy.registrationPassword(command.password());
        String passwordHash = passwords.hash(command.password());
        if (users.existsByEmail(email)) {
            verification.notifyExistingAccount(email);
            return Optional.empty();
        }
        var role = roles.findByName(RoleName.USER)
                .orElseThrow(() -> new IllegalStateException("Required USER role is missing"));
        User pending = new User(null, name, email, passwordHash, phone,
                role, UserStatus.ACTIVE, false, null, null);
        try {
            return Optional.of(AuthenticatedUser.from(verification.register(pending)));
        } catch (DuplicateEmailException duplicate) {
            verification.notifyExistingAccount(email);
            return Optional.empty();
        }
    }

    public AuthenticatedUser currentUser(Long userId) {
        if (userId == null || userId <= 0) { throw new InvalidCredentialsException(); }
        User user = users.findById(userId).orElseThrow(InvalidCredentialsException::new);
        if (user.getStatus() != UserStatus.ACTIVE || !user.isEmailVerified()
                || user.getRole() == null || user.getRole().getName() == null) {
            throw new InvalidCredentialsException();
        }
        return AuthenticatedUser.from(user);
    }

    /**
     * Two phases, so no database connection is held while BCrypt runs (it only needs CPU):
     * <ol>
     *   <li>No transaction: read the account (the read returns its connection at once) and check the password.</li>
     *   <li>One short transaction: lock the account row, make sure its security state is still the one the password
     *       was checked against, verify the TOTP code under that lock (a code succeeds once even under concurrent
     *       requests), then issue the session and stage its audit event. The tokens are returned only after commit.</li>
     * </ol>
     * Every outcome is audited: a success in the transaction that issues the session (no session without its
     * event), a refusal after the rollback.
     */
    public LoginResult login(LoginCommand command) {
        String account = AccountRef.of(command == null ? null : command.email());
        try {
            User checked = checkPassword(command);
            return transactions.execute(status -> completeLogin(checked, command.totpCode()));
        } catch (EmailNotVerifiedException refused) {
            audit.recordOutcome(AuditEvent.denied("auth.login", "account", account).with("reason", "email_unverified"));
            throw refused;
        } catch (TotpRequiredException refused) {
            audit.recordOutcome(AuditEvent.denied("auth.login", "account", account).with("reason", "totp_required"));
            throw refused;
        } catch (SecurityStateChangedException refused) {
            audit.recordOutcome(AuditEvent.denied("auth.login", "account", account).with("reason", "security_state_changed"));
            throw refused;
        } catch (InvalidCredentialsException refused) {
            audit.recordOutcome(AuditEvent.denied("auth.login", "account", account).with("reason", "invalid_credentials"));
            throw refused;
        }
    }

    /** The per-account login limit refused an attempt before it reached the password check. */
    public void loginThrottled(String rawEmail) {
        audit.recordOutcome(AuditEvent.denied("auth.login", "account", AccountRef.of(rawEmail))
                .with("reason", "throttled"));
    }

    /** Phase 1, outside any transaction. Refusals keep their old order: credentials first, then email. */
    private User checkPassword(LoginCommand command) {
        if (command == null) { throw new InvalidCredentialsException(); }
        String email;
        try { email = AuthInputPolicy.email(command.email()); }
        catch (InvalidAuthInputException invalid) { throw new InvalidCredentialsException(); }
        var user = users.findByEmail(email);
        boolean matches = passwords.matches(command.password(), user.map(User::getPasswordHash).orElse(dummyHash));
        if (!matches || user.isEmpty() || user.get().getStatus() != UserStatus.ACTIVE) {
            throw new InvalidCredentialsException();
        }
        if (!user.get().isEmailVerified()) {
            throw new EmailNotVerifiedException();
        }
        return user.get();
    }

    /** Phase 2, inside the login transaction. */
    private LoginResult completeLogin(User checked, String totpCode) {
        User current = users.lockForUpdate(checked.getId()).orElseThrow(SecurityStateChangedException::new);
        if (!sameSecurityState(checked, current)) {
            // Password, token version (password change/reset, logout everywhere) or status changed meanwhile.
            throw new SecurityStateChangedException();
        }
        // 2FA settings live on the locked row, so the state read here cannot change before commit.
        if (totp != null && !totp.verifyLogin(current.getId(), totpCode)) {
            throw new InvalidCredentialsException();
        }
        Instant now = clock.instant();
        LoginResult result = issueSession(current, now, now.plusSeconds(refreshTtlSeconds));
        audit.record(AuditEvent.succeeded("auth.login", "user", current.getId()).by(current.getId()));
        return result;
    }

    private static boolean sameSecurityState(User checked, User current) {
        return current.getStatus() == UserStatus.ACTIVE && current.isEmailVerified()
                && current.getRole() != null && current.getRole().getName() != null
                && current.getTokenVersion() == checked.getTokenVersion()
                && Objects.equals(current.getPasswordHash(), checked.getPasswordHash());
    }

    // A replay revokes the account's sessions even though the request returns 401.
    @Transactional(noRollbackFor = RefreshTokenReusedException.class)
    public LoginResult refresh(String rawRefreshToken) {
        try {
            LoginResult result = rotate(rawRefreshToken);
            Long userId = result.user().id();
            audit.record(AuditEvent.succeeded("auth.token_refreshed", "user", userId).by(userId));
            return result;
        } catch (RefreshTokenReusedException reused) {
            // Recorded with the revocation it caused (this exception does not roll back).
            audit.record(AuditEvent.denied("auth.token_refreshed", "session", null).with("reason", "reuse_detected"));
            throw reused;
        } catch (InvalidCredentialsException refused) {
            audit.recordOutcome(AuditEvent.denied("auth.token_refreshed", "session", null).with("reason", "invalid"));
            throw refused;
        }
    }

    private LoginResult rotate(String rawRefreshToken) {
        if (!canUseRefreshToken(rawRefreshToken)) {
            throw new InvalidCredentialsException();
        }
        String hash = sha256(rawRefreshToken.strip());
        Long ownerId = refreshTokens.lockOwner(hash).orElseThrow(InvalidCredentialsException::new);
        Instant now = clock.instant();
        var consumed = refreshTokens.consume(hash, now);
        if (consumed.status() == RefreshTokenRepository.Status.INVALID) throw new InvalidCredentialsException();

        User user = users.findById(ownerId).orElseThrow(InvalidCredentialsException::new);
        if (user.getStatus() != UserStatus.ACTIVE || !user.isEmailVerified()
                || user.getRole() == null || user.getRole().getName() == null
                || user.getTokenVersion() != consumed.tokenVersion()) {
            throw new InvalidCredentialsException();
        }
        if (consumed.status() == RefreshTokenRepository.Status.REUSED) {
            revokeSessions(ownerId, now);
            throw new RefreshTokenReusedException();
        }
        return issueSession(user, now, consumed.expiresAt());
    }

    @Transactional
    public void logout(Long userId) {
        if (userId == null || userId <= 0) { throw new InvalidCredentialsException(); }
        revokeSessions(userId, clock.instant());
        audit.record(AuditEvent.succeeded("auth.logout", "user", userId).by(userId));
    }

    @Transactional
    public Optional<Long> logoutWithRefreshToken(String rawRefreshToken) {
        if (!canUseRefreshToken(rawRefreshToken)) return Optional.empty();
        String hash = sha256(rawRefreshToken.strip());
        var owner = refreshTokens.lockOwner(hash);
        if (owner.isEmpty()) return Optional.empty();

        Long userId = owner.get();
        Instant now = clock.instant();
        var consumed = refreshTokens.consume(hash, now);
        if (consumed.status() == RefreshTokenRepository.Status.INVALID) return Optional.empty();
        User user = users.findById(userId).orElse(null);
        if (user == null || user.getTokenVersion() != consumed.tokenVersion()) return Optional.empty();

        // A concurrent refresh may have rotated this token before logout acquired the lock.
        revokeSessions(userId, now);
        audit.record(AuditEvent.succeeded("auth.logout", "user", userId).by(userId));
        return owner;
    }

    private boolean canUseRefreshToken(String token) {
        return refreshTokens != null && token != null && !token.isBlank() && token.length() <= 512;
    }

    private void revokeSessions(Long userId, Instant now) {
        users.revokeTokens(userId);
        if (refreshTokens != null) refreshTokens.revokeAllForUser(userId, now);
    }

    @Scheduled(fixedDelayString = "${auth.refresh-cleanup-interval-ms:60000}")
    public void expireRefreshTokens() {
        if (refreshTokens != null) refreshTokens.deleteExpired(clock.instant());
    }

    private LoginResult issueSession(User user, Instant now, Instant expiresAt) {
        IssuedToken access = tokens.issue(user.getId(), user.getTokenVersion());
        IssuedToken refresh = null;
        if (refreshTokens != null) {
            byte[] raw = new byte[32];
            RANDOM.nextBytes(raw);
            String opaque = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            refreshTokens.save(sha256(opaque), user.getId(), user.getTokenVersion(), now, expiresAt);
            var remaining = Duration.between(now, expiresAt);
            long seconds = remaining.getSeconds() + (remaining.getNano() == 0 ? 0 : 1);
            refresh = new IssuedToken(opaque, seconds);
        }
        return new LoginResult(access, refresh, AuthenticatedUser.from(user));
    }

    private static final class RefreshTokenReusedException extends InvalidCredentialsException { }

    /** Same 401 as a wrong password: the caller learns nothing, the audit trail records why. */
    private static final class SecurityStateChangedException extends InvalidCredentialsException { }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
