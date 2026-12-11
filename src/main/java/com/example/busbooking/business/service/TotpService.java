package com.example.busbooking.business.service;

import com.example.busbooking.business.port.repository.TotpRepository;
import com.example.busbooking.business.port.repository.UserRepository;
import com.example.busbooking.business.port.security.PasswordHasher;
import com.example.busbooking.business.port.security.TotpProvider;
import com.example.busbooking.domain.enums.RoleName;
import com.example.busbooking.domain.enums.UserStatus;
import com.example.busbooking.domain.exception.BusinessException;
import com.example.busbooking.domain.exception.ForbiddenOperationException;
import com.example.busbooking.domain.exception.InvalidCredentialsException;
import com.example.busbooking.domain.exception.InvalidVerificationCodeException;
import com.example.busbooking.domain.exception.TotpRequiredException;
import com.example.busbooking.domain.model.User;

import java.time.Clock;
import java.time.Duration;

public class TotpService {
    private static final Duration SETUP_WINDOW = Duration.ofMinutes(10);

    public record SetupResult(String secret, String otpauthUri) {
        @Override
        public String toString() { return "SetupResult[REDACTED]"; }
    }

    private final UserRepository users;
    private final TotpRepository repository;
    private final TotpProvider provider;
    private final PasswordHasher passwords;
    private final Clock clock;

    public TotpService(UserRepository users, TotpRepository repository, TotpProvider provider,
                       PasswordHasher passwords, Clock clock) {
        this.users = users;
        this.repository = repository;
        this.provider = provider;
        this.passwords = passwords;
        this.clock = clock;
    }

    public SetupResult setup(Long userId, String currentPassword, String currentCode) {
        User admin = requireAdmin(userId);
        var state = repository.findByUserId(userId).orElseThrow(InvalidCredentialsException::new);
        byte[] active = state.activeSecret();
        Long authorizedStep = null;
        if (active != null) {
            requirePassword(admin, currentPassword);
            authorizedStep = currentStep(userId, active, currentCode);
        }
        String secret = provider.generateSecret();
        if (!repository.savePendingSecret(userId, active, authorizedStep, provider.encryptSecret(userId, secret),
                clock.instant().plus(SETUP_WINDOW))) {
            throw new InvalidVerificationCodeException();
        }
        return new SetupResult(secret, provider.provisioningUri(admin.getEmail(), secret));
    }

    public void enable(Long userId, String code) {
        requireAdmin(userId);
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
    }

    public void disable(Long userId, String currentPassword, String code) {
        User admin = requireAdmin(userId);
        requirePassword(admin, currentPassword);
        byte[] active = repository.findByUserId(userId).map(TotpRepository.TotpState::activeSecret)
                .orElseThrow(() -> new BusinessException("2FA is not enabled"));
        if (!repository.disable(userId, active, currentStep(userId, active, code))) {
            throw new InvalidVerificationCodeException();
        }
    }

    public boolean verifyLogin(Long userId, String code) {
        var active = repository.findByUserId(userId).map(TotpRepository.TotpState::activeSecret);
        if (active.isEmpty()) return true;
        if (code == null || code.isBlank()) throw new TotpRequiredException();
        String secret = provider.decryptSecret(userId, active.get());
        var matched = provider.verifyCode(secret, code, clock.instant());
        return matched.isPresent() && repository.recordUsedStep(userId, active.get(), matched.getAsLong());
    }

    private void requirePassword(User user, String currentPassword) {
        if (currentPassword == null || !passwords.matches(currentPassword, user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
    }

    private long currentStep(Long userId, byte[] active, String code) {
        return provider.verifyCode(provider.decryptSecret(userId, active), code, clock.instant())
                .orElseThrow(InvalidVerificationCodeException::new);
    }

    private User requireAdmin(Long userId) {
        if (userId == null || userId <= 0) { throw new InvalidCredentialsException(); }
        User user = users.findById(userId).orElseThrow(InvalidCredentialsException::new);
        if (user.getStatus() != UserStatus.ACTIVE || !user.isEmailVerified() || user.getRole() == null) {
            throw new InvalidCredentialsException();
        }
        RoleName role = user.getRole().getName();
        if (role != RoleName.ADMIN && role != RoleName.SUPER_ADMIN) {
            throw new ForbiddenOperationException("2FA is restricted to ADMIN and SUPER_ADMIN accounts");
        }
        return user;
    }
}
