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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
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
        this.audit = audit;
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
     * Every outcome is audited. A success is staged in the transaction that issues the session, so a session
     * never exists without its event; refusals are recorded after the rollback even though the request fails.
     */
    @Transactional
    public LoginResult login(LoginCommand command) {
        String account = AccountRef.of(command == null ? null : command.email());
        try {
            LoginResult result = authenticate(command);
            Long userId = result.user().id();
            audit.record(AuditEvent.succeeded("auth.login", "user", userId).by(userId));
            return result;
        } catch (EmailNotVerifiedException refused) {
            audit.recordOutcome(AuditEvent.denied("auth.login", "account", account).with("reason", "email_unverified"));
            throw refused;
        } catch (TotpRequiredException refused) {
            audit.recordOutcome(AuditEvent.denied("auth.login", "account", account).with("reason", "totp_required"));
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

    private LoginResult authenticate(LoginCommand command) {
        if (command == null) { throw new InvalidCredentialsException(); }
        String email;
        try { email = AuthInputPolicy.email(command.email()); }
        catch (InvalidAuthInputException invalid) { throw new InvalidCredentialsException(); }
        var user = users.findByEmail(email);
        boolean matches = passwords.matches(command.password(), user.map(User::getPasswordHash).orElse(dummyHash));
        if (!matches || user.isEmpty() || user.get().getStatus() != UserStatus.ACTIVE) {
            throw new InvalidCredentialsException();
        }
        User authenticated = user.get();
        if (!authenticated.isEmailVerified()) {
            throw new EmailNotVerifiedException();
        }
        if (totp != null && !totp.verifyLogin(authenticated.getId(), command.totpCode())) {
            throw new InvalidCredentialsException();
        }
        Instant now = clock.instant();
        return issueSession(authenticated, now, now.plusSeconds(refreshTtlSeconds));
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

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
