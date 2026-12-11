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

public class TotpService {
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

    public SetupResult setup(Long userId) {
        User admin = requireAdmin(userId);
        String secret = provider.generateSecret();
        if (!repository.savePendingSecret(admin.getId(), provider.encryptSecret(admin.getId(), secret))) {
            throw new BusinessException("Disable the existing authenticator before setting up another one");
        }
        return new SetupResult(secret, provider.provisioningUri(admin.getEmail(), secret));
    }

    public void enable(Long userId, String code) {
        User admin = requireAdmin(userId);
        var state = repository.findByUserId(admin.getId())
                .filter(s -> s.encryptedSecret() != null)
                .orElseThrow(() -> new BusinessException("2FA setup has not been initiated"));
        String secret = provider.decryptSecret(admin.getId(), state.encryptedSecret());
        long matchedStep = provider.verifyCode(secret, code, clock.instant())
                .orElseThrow(InvalidVerificationCodeException::new);
        if (!repository.enable(admin.getId(), state.encryptedSecret(), matchedStep)) {
            throw new BusinessException("Unable to enable 2FA");
        }
    }

    public void disable(Long userId, String currentPassword, String code) {
        User admin = requireAdmin(userId);
        if (currentPassword == null || !passwords.matches(currentPassword, admin.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }
        var state = repository.findByUserId(admin.getId())
                .filter(s -> s.enabled() && s.encryptedSecret() != null)
                .orElseThrow(() -> new BusinessException("2FA is not enabled"));
        String secret = provider.decryptSecret(admin.getId(), state.encryptedSecret());
        long matchedStep = provider.verifyCode(secret, code, clock.instant())
                .orElseThrow(InvalidVerificationCodeException::new);
        if (!repository.recordUsedStep(admin.getId(), matchedStep)) {
            throw new InvalidVerificationCodeException();
        }
        repository.disable(admin.getId());
    }

    public boolean verifyLogin(Long userId, String code) {
        var opt = repository.findByUserId(userId);
        if (opt.isEmpty() || !opt.get().enabled() || opt.get().encryptedSecret() == null) {
            return true;
        }
        if (code == null || code.isBlank()) {
            throw new TotpRequiredException();
        }
        String secret = provider.decryptSecret(userId, opt.get().encryptedSecret());
        var matched = provider.verifyCode(secret, code, clock.instant());
        return matched.isPresent() && repository.recordUsedStep(userId, matched.getAsLong());
    }

    public record Status(boolean enabled, boolean setupPending) { }

    public Status status(Long userId) {
        User admin = requireAdmin(userId);
        return repository.findByUserId(admin.getId())
                .map(s -> new Status(s.enabled(), !s.enabled() && s.encryptedSecret() != null))
                .orElse(new Status(false, false));
    }

    private User requireAdmin(Long userId) {
        if (userId == null || userId <= 0) { throw new InvalidCredentialsException(); }
        User user = users.findById(userId).orElseThrow(InvalidCredentialsException::new);
        if (user.getStatus() != UserStatus.ACTIVE || !user.isEmailVerified() || user.getRole() == null) {
            throw new InvalidCredentialsException();
        }
        RoleName role = user.getRole().getName();
        if (role != RoleName.ADMIN) {
            throw new ForbiddenOperationException("2FA is restricted to ADMIN accounts");
        }
        return user;
    }
}
