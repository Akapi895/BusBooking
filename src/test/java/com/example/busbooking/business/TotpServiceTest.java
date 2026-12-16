package com.example.busbooking.business;

import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.identity.internal.port.RefreshTokenRepository;
import com.example.busbooking.platform.api.ForbiddenOperationException;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.application.IssuedToken;
import com.example.busbooking.identity.internal.application.LoginCommand;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.security.Rfc6238TotpProvider;
import com.example.busbooking.identity.internal.domain.Role;
import com.example.busbooking.identity.internal.domain.RoleName;
import com.example.busbooking.identity.internal.port.RoleRepository;
import com.example.busbooking.identity.internal.port.TokenProvider;
import com.example.busbooking.identity.internal.port.TotpRepository;
import com.example.busbooking.identity.internal.domain.TotpRequiredException;
import com.example.busbooking.identity.internal.application.TotpService;
import com.example.busbooking.identity.internal.domain.User;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationKind;
import com.example.busbooking.notification.api.NotificationRequest;
import com.example.busbooking.notification.api.SecurityAlert;
import com.example.busbooking.identity.internal.domain.UserStatus;
import com.example.busbooking.platform.api.PayloadCipher;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TotpServiceTest {
    private static final String TEST_AES_KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    @Test
    void matchesRfc6238TestVectorsAndBase32RoundTrip() {
        byte[] rfcKey = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        String encoded = Rfc6238TotpProvider.encodeBase32(rfcKey);
        assertThat(Rfc6238TotpProvider.decodeBase32(encoded)).isEqualTo(rfcKey);
        assertThat(Rfc6238TotpProvider.generateCode(rfcKey, 59L / 30L)).isEqualTo("287082");
        assertThat(Rfc6238TotpProvider.generateCode(rfcKey, 1111111109L / 30L)).isEqualTo("081804");
    }

    @Test
    void restrictsSetupToAdmins() {
        var users = mock(UserRepository.class);
        var repo = mock(TotpRepository.class);
        var passwords = mock(PasswordHasher.class);
        var provider = new Rfc6238TotpProvider(new PayloadCipher(TEST_AES_KEY), "busbooking");
        var service = new TotpService(users, repo, provider, passwords, Clock.fixed(Instant.ofEpochSecond(1_800_000_000L), ZoneOffset.UTC), mock(com.example.busbooking.audit.api.AuditRecorder.class), mock(RefreshTokenRepository.class),
                mock(NotificationCommands.class), TransactionOperations.withoutTransaction());

        User regularUser = new User(5L, "Regular", "user@example.com", "hash", "0901234567",
                new Role(1L, RoleName.USER), UserStatus.ACTIVE, true, null, null);
        when(users.findById(5L)).thenReturn(Optional.of(regularUser));

        assertThatThrownBy(() -> service.setup(5L, 0, null, null, null)).isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(repo);
    }

    @Test
    void adminSetupEnableLoginAndReplayProtectionWorkEndToEnd() throws Exception {
        var users = mock(UserRepository.class);
        var roles = mock(RoleRepository.class);
        var repo = mock(TotpRepository.class);
        var passwords = mock(PasswordHasher.class);
        var tokens = mock(TokenProvider.class);
        var verification = mock(EmailVerificationService.class);
        Instant now = Instant.ofEpochSecond(1_800_000_000L);
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        var provider = new Rfc6238TotpProvider(new PayloadCipher(TEST_AES_KEY), "busbooking");
        var notifications = mock(NotificationCommands.class);
        var totpService = new TotpService(users, repo, provider, passwords, clock, mock(com.example.busbooking.audit.api.AuditRecorder.class), mock(RefreshTokenRepository.class),
                notifications, TransactionOperations.withoutTransaction());
        var authService = new AuthService(users, roles, passwords, tokens, verification,
                mock(RefreshTokenRepository.class), totpService, clock, 604_800L,
                mock(com.example.busbooking.audit.api.AuditRecorder.class), TransactionOperations.withoutTransaction());

        User admin = new User(2L, "Admin", "admin@example.com", "admin-hash", "0901234567",
                new Role(2L, RoleName.ADMIN), UserStatus.ACTIVE, true, null, null);
        when(users.findById(2L)).thenReturn(Optional.of(admin));
        when(users.findByEmail("admin@example.com")).thenReturn(Optional.of(admin));
        when(users.lockForUpdate(2L)).thenReturn(Optional.of(admin));
        when(users.lockForLogin(2L)).thenReturn(Optional.of(admin));
        when(passwords.matches("AdminPass123", "admin-hash")).thenReturn(true);
        when(tokens.issue(2L, 0)).thenReturn(new IssuedToken("access-admin", 900));

        var savedSecret = new AtomicReference<byte[]>();
        when(repo.findByUserId(2L)).thenReturn(Optional.of(new TotpRepository.TotpState(null, null, null, null,
                // SHA-256 of the setup code used below
                java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                        .digest("A1B2C3D4E5F6A1B2C3D4E5F6".getBytes(java.nio.charset.StandardCharsets.UTF_8))), now.plusSeconds(60))));
        when(repo.savePendingSecret(eq(2L), isNull(), isNull(), any(), any()))
                .thenAnswer(call -> { savedSecret.set(call.getArgument(3)); return true; });

        var setup = totpService.setup(2L, 0, "AdminPass123", null, "A1B2C3D4E5F6A1B2C3D4E5F6");
        assertThat(setup.otpauthUri()).startsWith("otpauth://totp/busbooking:admin%40example.com?secret=" + setup.secret());

        long step = Math.floorDiv(now.getEpochSecond(), 30L);
        String code = Rfc6238TotpProvider.generateCode(Rfc6238TotpProvider.decodeBase32(setup.secret()), step);

        when(repo.findByUserId(2L)).thenReturn(Optional.of(new TotpRepository.TotpState(null, savedSecret.get(), now.plusSeconds(600))));
        when(repo.enable(2L, savedSecret.get(), step, now)).thenReturn(true);
        totpService.enable(2L, 0, code);
        verify(repo).enable(2L, savedSecret.get(), step, now);
        verify(notifications).enqueue(alert("admin@example.com", SecurityAlert.TOTP_ENABLED));

        when(repo.findByUserId(2L)).thenReturn(Optional.of(new TotpRepository.TotpState(savedSecret.get(), null, null)));
        when(repo.recordUsedStep(2L, savedSecret.get(), step)).thenReturn(true, false);

        String wrongCode = code.equals("000000") ? "111111" : "000000";
        assertThatThrownBy(() -> authService.login(new LoginCommand("admin@example.com", "AdminPass123")))
                .isInstanceOf(TotpRequiredException.class);
        assertThatThrownBy(() -> authService.login(new LoginCommand("admin@example.com", "AdminPass123", wrongCode)))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThat(authService.login(new LoginCommand("admin@example.com", "AdminPass123", code)).token().value())
                .isEqualTo("access-admin");
        assertThatThrownBy(() -> authService.login(new LoginCommand("admin@example.com", "AdminPass123", code)))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(notifications, never()).enqueue(alert("admin@example.com", SecurityAlert.TOTP_LOCKED));

        // The failure that engages the lock tells the owner.
        when(repo.recordFailedAttempt(eq(2L), anyInt(), any())).thenReturn(true);
        assertThatThrownBy(() -> authService.login(new LoginCommand("admin@example.com", "AdminPass123", wrongCode)))
                .isInstanceOf(InvalidCredentialsException.class);
        verify(notifications).enqueue(alert("admin@example.com", SecurityAlert.TOTP_LOCKED));
    }

    private static NotificationRequest alert(String email, SecurityAlert alert) {
        return argThat(request -> request.kind() == NotificationKind.SECURITY_ALERT && email.equals(request.recipient())
                && alert.name().equals(request.data().get("alert")));
    }
}
