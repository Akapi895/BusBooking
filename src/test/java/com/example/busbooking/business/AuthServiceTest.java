package com.example.busbooking.business;

import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.application.TotpService;
import com.example.busbooking.identity.internal.domain.EmailNotVerifiedException;
import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.application.IssuedToken;
import com.example.busbooking.identity.internal.application.LoginCommand;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.RefreshTokenRepository;
import com.example.busbooking.identity.internal.application.RegisterCommand;
import com.example.busbooking.identity.internal.domain.Role;
import com.example.busbooking.identity.internal.domain.RoleName;
import com.example.busbooking.identity.internal.port.RoleRepository;
import com.example.busbooking.identity.internal.port.TokenProvider;
import com.example.busbooking.identity.internal.domain.User;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.domain.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final RoleRepository roles = mock(RoleRepository.class);
    private final PasswordHasher passwords = mock(PasswordHasher.class);
    private final TokenProvider tokens = mock(TokenProvider.class);
    private final EmailVerificationService verification = mock(EmailVerificationService.class);
    private final RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
    private final TotpService totp = mock(TotpService.class);
    private final AuditRecorder audit = mock(AuditRecorder.class);
    private AuthService auth;
    private final Role role = new Role(1L, RoleName.USER);

    @BeforeEach
    void setUp() {
        when(passwords.hash(anyString())).thenReturn("hash-fixture");
        auth = auth(refreshTokens, Clock.systemUTC());
        when(totp.verifyLogin(eq(10L), any())).thenReturn(TotpService.LoginFactor.PASSED);
        when(roles.findByName(RoleName.USER)).thenReturn(Optional.of(role));
        // Unless a test says otherwise, the account row is unchanged when login locks it in its second phase.
        when(users.lockForLogin(10L)).thenAnswer(call -> users.findByEmail("hoang@example.com"));
    }

    @Test
    void registersUserWithNormalizedContactAndUnverifiedEmail() {
        when(verification.register(any())).thenAnswer(invocation -> {
            User pending = invocation.getArgument(0);
            assertThat(pending.getEmail()).isEqualTo("hoang@example.com");
            assertThat(pending.getFullName()).isEqualTo("Nguyễn Văn Huy Hoàng");
            assertThat(pending.getPhone()).isEqualTo("0901234567");
            assertThat(pending.getStatus()).isEqualTo(UserStatus.ACTIVE);
            assertThat(pending.isEmailVerified()).isFalse();
            assertThat(pending.getRole().getName()).isEqualTo(RoleName.USER);
            assertThat(pending.getPasswordHash()).isEqualTo("hash-fixture");
            return pending;
        });
        var result = auth.register(new RegisterCommand(" Nguyễn Văn Huy Hoàng ",
                " Hoang@Example.COM ", " Password!123 ", "+84901234567")).orElseThrow();
        assertThat(result.emailVerified()).isFalse();
        assertThat(result.toString()).doesNotContain("hash-fixture", "Password!123");
        verify(passwords).hash(" Password!123 ");
        verifyNoInteractions(tokens);
    }

    @Test
    void duplicateRegistrationReturnsEmptyAndNotifiesOwnerAfterHashing() {
        when(users.existsByEmail("hoang@example.com")).thenReturn(true);
        assertThat(auth.register(validRegistration())).isEmpty();
        verify(verification).notifyExistingAccount("hoang@example.com");
        verify(verification, never()).register(any());
        verifyNoInteractions(tokens);
        verify(passwords, times(1)).hash(anyString());
    }

    @Test
    void missingSeedIsASystemError() {
        when(roles.findByName(RoleName.USER)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> auth.register(validRegistration())).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(verification, tokens);
    }

    @Test
    void rejectsInvalidRegistrationFieldsBeforePersistence() {
        for (RegisterCommand invalid : new RegisterCommand[] {
                new RegisterCommand(" ", "hoang@example.com", "BusTrip2026!", "0901234567"),
                new RegisterCommand("Hoang", "bad-email", "BusTrip2026!", "0901234567"),
                new RegisterCommand("Hoang", "hoang@example.com", "short", "0901234567"),
                new RegisterCommand("Hoang", "hoang@example.com", "a".repeat(129), "0901234567"),
                new RegisterCommand("Hoang", "hoang@example.com", "BusTrip2026!", "+14155552671"),
                new RegisterCommand("Hoang", "hoang@example.com", "BusTrip2026!", "0123456789"),
                new RegisterCommand("Hoang", "hoang@example.com", "BusTrip2026!", null) }) {
            assertThatThrownBy(() -> auth.register(invalid)).isInstanceOf(InvalidAuthInputException.class);
        }
        assertThatThrownBy(() -> auth.register(null)).isInstanceOf(InvalidAuthInputException.class);
        verifyNoInteractions(users, verification, tokens);
    }

    @Test
    void acceptsVietnameseLandlineAndUnicodePassword() {
        when(verification.register(any())).thenAnswer(invocation -> invocation.getArgument(0));
        assertThat(auth.register(new RegisterCommand("Hoang", "hoang@example.com",
                "ắ".repeat(24) + "A!", "+842412345678")).orElseThrow().phone()).isEqualTo("02412345678");
    }

    @Test
    void logsInOnlyVerifiedActiveUserAndUsesSeconds() {
        when(users.findByEmail("hoang@example.com")).thenReturn(Optional.of(user(UserStatus.ACTIVE, true)));
        when(passwords.matches("BusTrip2026!", "hash-fixture")).thenReturn(true);
        when(tokens.issue(10L, 0)).thenReturn(new IssuedToken("test-only-token", 3600));
        var result = auth.login(new LoginCommand(" HOANG@EXAMPLE.COM ", "BusTrip2026!"));
        assertThat(result.token().expiresInSeconds()).isEqualTo(3600);
        assertThat(result.user().id()).isEqualTo(10L);
        assertThat(result.toString()).doesNotContain("test-only-token", "hash-fixture");
        verify(tokens).issue(10L, 0);
    }

    @Test
    void refusesLoginWhenTheSecurityStateChangedAfterThePasswordCheck() {
        when(users.findByEmail("hoang@example.com")).thenReturn(Optional.of(user(UserStatus.ACTIVE, true)));
        when(passwords.matches("BusTrip2026!", "hash-fixture")).thenReturn(true);
        User passwordChanged = new User(10L, "Hoang", "hoang@example.com", "other-hash", "0901234567",
                role, UserStatus.ACTIVE, true, null, null);
        User revoked = new User(10L, "Hoang", "hoang@example.com", "hash-fixture", "0901234567",
                role, UserStatus.ACTIVE, true, null, null, 1);
        for (var changed : java.util.List.of(Optional.<User>empty(), Optional.of(passwordChanged), Optional.of(revoked),
                Optional.of(user(UserStatus.INACTIVE, true)), Optional.of(user(UserStatus.ACTIVE, false)))) {
            doReturn(changed).when(users).lockForLogin(10L);
            assertThatThrownBy(() -> auth.login(new LoginCommand("hoang@example.com", "BusTrip2026!")))
                    .isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid email or password");
        }
        verifyNoInteractions(tokens, refreshTokens);
        verify(audit, never()).record(any());
        verify(audit, times(5)).recordOutcome(argThat(event ->
                "security_state_changed".equals(event.metadata().get("reason"))));
    }

    @Test
    void deniesWrongPasswordAndDoesNotIssueToken() {
        when(users.findByEmail("hoang@example.com")).thenReturn(Optional.of(user(UserStatus.ACTIVE, true)));
        assertThatThrownBy(() -> auth.login(new LoginCommand("hoang@example.com", "wrong")))
                .isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid email or password");
        verifyNoInteractions(tokens);
    }

    @Test
    void deniesInactiveWithInvalidCredentialsAndUnverifiedOnlyAfterPasswordMatch() {
        when(users.findByEmail("hoang@example.com")).thenReturn(Optional.of(user(UserStatus.INACTIVE, true)));
        when(passwords.matches("BusTrip2026!", "hash-fixture")).thenReturn(true);
        assertThatThrownBy(() -> auth.login(new LoginCommand("hoang@example.com", "BusTrip2026!")))
                .isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid email or password");

        when(users.findByEmail("hoang@example.com")).thenReturn(Optional.of(user(UserStatus.ACTIVE, false)));
        when(passwords.matches("wrong", "hash-fixture")).thenReturn(false);
        assertThatThrownBy(() -> auth.login(new LoginCommand("hoang@example.com", "wrong")))
                .isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid email or password");

        assertThatThrownBy(() -> auth.login(new LoginCommand("hoang@example.com", "BusTrip2026!")))
                .isInstanceOf(EmailNotVerifiedException.class).hasMessage("Email address is not verified");
        verifyNoInteractions(tokens);
    }

    @Test
    void alwaysInvokesPasswordCheckForUnknownEmail() {
        when(users.findByEmail("missing@example.com")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> auth.login(new LoginCommand("missing@example.com", "BusTrip2026!")))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(passwords).matches("BusTrip2026!", null);
        verify(passwords, never()).hash(anyString());
        verifyNoInteractions(tokens);
    }

    @Test
    void doesNotDisguiseDatabaseOrTokenProviderOutagesAsInvalidCredentials() {
        when(users.findByEmail("hoang@example.com")).thenThrow(new IllegalStateException("database unavailable"));
        assertThatThrownBy(() -> auth.login(new LoginCommand("hoang@example.com", "BusTrip2026!")))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(tokens);
    }

    @Test
    void tokenProviderFailureRemainsASystemError() {
        when(users.findByEmail("hoang@example.com")).thenReturn(Optional.of(user(UserStatus.ACTIVE, true)));
        when(passwords.matches("BusTrip2026!", "hash-fixture")).thenReturn(true);
        when(tokens.issue(10L, 0)).thenThrow(new IllegalStateException("token provider unavailable"));
        assertThatThrownBy(() -> auth.login(new LoginCommand("hoang@example.com", "BusTrip2026!")))
                .isInstanceOf(IllegalStateException.class).hasMessage("token provider unavailable");
    }

    @Test
    void rejectsMissingOrMalformedLoginWithoutIssuingTokens() {
        assertThatThrownBy(() -> auth.login(null)).isInstanceOf(InvalidCredentialsException.class);
        assertThatThrownBy(() -> auth.login(new LoginCommand("invalid", "BusTrip2026!")))
                .isInstanceOf(InvalidCredentialsException.class);
        verifyNoInteractions(tokens);
    }

    @Test
    void sensitiveCommandsAndTokenResultsAreRedacted() {
        assertThat(validRegistration().toString()).doesNotContain("BusTrip2026!");
        assertThat(new LoginCommand("hoang@example.com", "BusTrip2026!").toString()).doesNotContain("BusTrip2026!");
        assertThat(new com.example.busbooking.identity.internal.application.VerifyEmailCommand("hoang@example.com", "123456", "BusTrip2026!").toString())
                .doesNotContain("123456");
        assertThat(new IssuedToken("secret-token", 60).toString()).doesNotContain("secret-token");
    }

    @Test
    void loginIssuesRefreshTokenAndRefreshRotatesAndDetectsReuse() {
        var refreshRepo = mock(RefreshTokenRepository.class);
        var fixedClock = Clock.fixed(Instant.parse("2026-12-08T00:00:00Z"), ZoneOffset.UTC);
        var sessionAuth = auth(refreshRepo, fixedClock);
        var active = user(UserStatus.ACTIVE, true);
        when(users.findByEmail("hoang@example.com")).thenReturn(Optional.of(active));
        when(users.findById(10L)).thenReturn(Optional.of(active));
        when(passwords.matches("BusTrip2026!", "hash-fixture")).thenReturn(true);
        when(tokens.issue(10L, 0)).thenReturn(new IssuedToken("access-1", 900), new IssuedToken("access-2", 900));

        var login = sessionAuth.login(new LoginCommand("hoang@example.com", "BusTrip2026!"));
        assertThat(login.refreshToken()).isNotNull();
        assertThat(login.refreshToken().expiresInSeconds()).isEqualTo(604_800L);
        verify(refreshRepo).save(anyString(), eq(10L), eq(0), eq(fixedClock.instant()),
                eq(fixedClock.instant().plusSeconds(604_800L)));

        when(refreshRepo.lockOwner(anyString())).thenReturn(Optional.of(10L));
        var expiresAt = fixedClock.instant().plusSeconds(60);
        when(refreshRepo.consume(anyString(), eq(fixedClock.instant())))
                .thenReturn(RefreshTokenRepository.ConsumeResult.valid(0, expiresAt));
        var refreshed = sessionAuth.refresh(login.refreshToken().value());
        assertThat(refreshed.token().value()).isEqualTo("access-2");
        assertThat(refreshed.refreshToken().value()).isNotEqualTo(login.refreshToken().value());

        assertThat(refreshed.refreshToken().expiresInSeconds()).isEqualTo(60);
        verify(refreshRepo).save(anyString(), eq(10L), eq(0), eq(fixedClock.instant()), eq(expiresAt));

        when(refreshRepo.consume(anyString(), eq(fixedClock.instant())))
                .thenReturn(RefreshTokenRepository.ConsumeResult.reused(0));
        assertThatThrownBy(() -> sessionAuth.refresh(login.refreshToken().value()))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(users).revokeTokens(10L);

        sessionAuth.logout(10L);
        verify(refreshRepo, times(2)).revokeAllForUser(10L, fixedClock.instant());
    }

    @Test
    void adminSessionsLastTwelveHoursWhileUserSessionsKeepTheRefreshLifetime() {
        var refreshRepo = mock(RefreshTokenRepository.class);
        var fixedClock = Clock.fixed(Instant.parse("2026-12-08T00:00:00Z"), ZoneOffset.UTC);
        var sessionAuth = auth(refreshRepo, fixedClock);
        when(passwords.matches("BusTrip2026!", "hash-fixture")).thenReturn(true);
        when(tokens.issue(10L, 0)).thenReturn(new IssuedToken("access", 900));

        when(users.findByEmail("hoang@example.com")).thenReturn(Optional.of(admin()));
        var adminLogin = sessionAuth.login(new LoginCommand("hoang@example.com", "BusTrip2026!"));
        assertThat(adminLogin.refreshToken().expiresInSeconds()).isEqualTo(12 * 3600L);
        verify(refreshRepo).save(anyString(), eq(10L), eq(0), eq(fixedClock.instant()),
                eq(fixedClock.instant().plus(java.time.Duration.ofHours(12))));

        when(users.findByEmail("hoang@example.com")).thenReturn(Optional.of(user(UserStatus.ACTIVE, true)));
        var userLogin = sessionAuth.login(new LoginCommand("hoang@example.com", "BusTrip2026!"));
        assertThat(userLogin.refreshToken().expiresInSeconds()).isEqualTo(604_800L);
    }

    @Test
    void adminRefreshIsRefusedAfterThirtyIdleMinutesButUserRefreshIsNot() {
        var refreshRepo = mock(RefreshTokenRepository.class);
        var now = Instant.parse("2026-12-08T10:00:00Z");
        var sessionAuth = auth(refreshRepo, Clock.fixed(now, ZoneOffset.UTC));
        when(refreshRepo.lockOwner(anyString())).thenReturn(Optional.of(10L));
        when(tokens.issue(10L, 0)).thenReturn(new IssuedToken("access", 900));
        var absolute = now.plus(java.time.Duration.ofHours(2));

        when(users.findById(10L)).thenReturn(Optional.of(admin()));
        when(refreshRepo.consume(anyString(), eq(now))).thenReturn(RefreshTokenRepository.ConsumeResult.valid(
                0, absolute, now.minus(java.time.Duration.ofMinutes(29))));
        assertThat(sessionAuth.refresh("token-recent").refreshToken().expiresInSeconds()).isEqualTo(7200L);

        when(refreshRepo.consume(anyString(), eq(now))).thenReturn(RefreshTokenRepository.ConsumeResult.valid(
                0, absolute, now.minus(java.time.Duration.ofMinutes(31))));
        assertThatThrownBy(() -> sessionAuth.refresh("token-idle"))
                .isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid email or password");
        verify(audit).recordOutcome(argThat(event -> "idle_timeout".equals(event.metadata().get("reason"))));
        verify(users, never()).revokeTokens(10L);

        when(users.findById(10L)).thenReturn(Optional.of(user(UserStatus.ACTIVE, true)));
        assertThat(sessionAuth.refresh("token-user").user().id()).isEqualTo(10L);
    }

    @Test
    void rejectedOrLockedTotpCodesFailWithTheSame401AndAuditTheReason() {
        when(users.findByEmail("hoang@example.com")).thenReturn(Optional.of(admin()));
        when(passwords.matches("BusTrip2026!", "hash-fixture")).thenReturn(true);
        var factors = new TotpService.LoginFactor[] {TotpService.LoginFactor.REJECTED,
                TotpService.LoginFactor.LOCKED_OUT, TotpService.LoginFactor.LOCKED};
        var reasons = new String[] {"totp_invalid", "totp_locked_out", "totp_locked"};
        for (int i = 0; i < factors.length; i++) {
            when(totp.verifyLogin(eq(10L), any())).thenReturn(factors[i]);
            assertThatThrownBy(() -> auth.login(new LoginCommand("hoang@example.com", "BusTrip2026!", "123456")))
                    .isInstanceOf(InvalidCredentialsException.class).hasMessage("Invalid email or password");
            String reason = reasons[i];
            verify(audit).recordOutcome(argThat(event -> reason.equals(event.metadata().get("reason"))));
        }
        // The lockout itself is recorded in the transaction that counted the attempt.
        verify(audit).record(argThat(event -> event.action().equals("auth.totp_locked")));
        verifyNoInteractions(tokens, refreshTokens);
    }

    private User admin() {
        return new User(10L, "Hoang", "hoang@example.com", "hash-fixture", "0901234567",
                new Role(2L, RoleName.ADMIN), UserStatus.ACTIVE, true, null, null);
    }

    private AuthService auth(RefreshTokenRepository sessions, Clock clock) {
        return new AuthService(users, roles, passwords, tokens, verification, sessions, totp, clock, 604_800L,
                audit, TransactionOperations.withoutTransaction());
    }

    private RegisterCommand validRegistration() {
        return new RegisterCommand("Hoang", "hoang@example.com", "BusTrip2026!", "0901234567");
    }

    private User user(UserStatus status, boolean verified) {
        return new User(10L, "Hoang", "hoang@example.com", "hash-fixture", "0901234567",
                role, status, verified, null, null);
    }
}
