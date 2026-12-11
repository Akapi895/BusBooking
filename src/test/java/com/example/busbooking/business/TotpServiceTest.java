package com.example.busbooking.business;

import com.example.busbooking.business.command.LoginCommand;
import com.example.busbooking.business.port.repository.RoleRepository;
import com.example.busbooking.business.port.repository.TotpRepository;
import com.example.busbooking.business.port.repository.UserRepository;
import com.example.busbooking.business.port.security.PasswordHasher;
import com.example.busbooking.business.port.security.TokenProvider;
import com.example.busbooking.business.result.IssuedToken;
import com.example.busbooking.business.service.AuthService;
import com.example.busbooking.business.service.EmailVerificationService;
import com.example.busbooking.business.service.TotpService;
import com.example.busbooking.domain.enums.RoleName;
import com.example.busbooking.domain.enums.UserStatus;
import com.example.busbooking.domain.exception.ForbiddenOperationException;
import com.example.busbooking.domain.exception.InvalidCredentialsException;
import com.example.busbooking.domain.exception.TotpRequiredException;
import com.example.busbooking.domain.model.Role;
import com.example.busbooking.domain.model.User;
import com.example.busbooking.security.Rfc6238TotpProvider;
import com.example.busbooking.security.VerificationPayloadCipher;
import org.junit.jupiter.api.Test;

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
    void restrictsSetupToAdminAndSuperAdmin() {
        var users = mock(UserRepository.class);
        var repo = mock(TotpRepository.class);
        var passwords = mock(PasswordHasher.class);
        var provider = new Rfc6238TotpProvider(new VerificationPayloadCipher(TEST_AES_KEY), "busbooking");
        var service = new TotpService(users, repo, provider, passwords, Clock.fixed(Instant.ofEpochSecond(1_800_000_000L), ZoneOffset.UTC));

        User regularUser = new User(5L, "Regular", "user@example.com", "hash", "0901234567",
                new Role(1L, RoleName.USER), UserStatus.ACTIVE, true, null, null);
        when(users.findById(5L)).thenReturn(Optional.of(regularUser));

        assertThatThrownBy(() -> service.setup(5L, null, null)).isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(repo);
    }

    @Test
    void adminSetupEnableLoginAndReplayProtectionWorkEndToEnd() {
        var users = mock(UserRepository.class);
        var roles = mock(RoleRepository.class);
        var repo = mock(TotpRepository.class);
        var passwords = mock(PasswordHasher.class);
        var tokens = mock(TokenProvider.class);
        var verification = mock(EmailVerificationService.class);
        Instant now = Instant.ofEpochSecond(1_800_000_000L);
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        var provider = new Rfc6238TotpProvider(new VerificationPayloadCipher(TEST_AES_KEY), "busbooking");
        var totpService = new TotpService(users, repo, provider, passwords, clock);
        when(passwords.hash(anyString())).thenReturn("dummy");
        var authService = new AuthService(users, roles, passwords, tokens, verification, null, totpService, clock, 604_800L);

        User admin = new User(2L, "Admin", "admin@example.com", "admin-hash", "0901234567",
                new Role(2L, RoleName.ADMIN), UserStatus.ACTIVE, true, null, null);
        when(users.findById(2L)).thenReturn(Optional.of(admin));
        when(users.findByEmail("admin@example.com")).thenReturn(Optional.of(admin));
        when(passwords.matches("AdminPass123", "admin-hash")).thenReturn(true);
        when(tokens.issue(2L, 0)).thenReturn(new IssuedToken("access-admin", 900));

        var savedSecret = new AtomicReference<byte[]>();
        when(repo.findByUserId(2L)).thenReturn(Optional.of(new TotpRepository.TotpState(null, null, null)));
        when(repo.savePendingSecret(eq(2L), isNull(), isNull(), any(), any()))
                .thenAnswer(call -> { savedSecret.set(call.getArgument(3)); return true; });

        var setup = totpService.setup(2L, null, null);
        assertThat(setup.otpauthUri()).startsWith("otpauth://totp/busbooking:admin%40example.com?secret=" + setup.secret());

        long step = Math.floorDiv(now.getEpochSecond(), 30L);
        String code = Rfc6238TotpProvider.generateCode(Rfc6238TotpProvider.decodeBase32(setup.secret()), step);

        when(repo.findByUserId(2L)).thenReturn(Optional.of(new TotpRepository.TotpState(null, savedSecret.get(), now.plusSeconds(600))));
        when(repo.enable(2L, savedSecret.get(), step, now)).thenReturn(true);
        totpService.enable(2L, code);
        verify(repo).enable(2L, savedSecret.get(), step, now);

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
    }
}
