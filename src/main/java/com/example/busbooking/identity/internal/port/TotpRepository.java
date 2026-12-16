package com.example.busbooking.identity.internal.port;

import java.time.Instant;
import java.util.Optional;

public interface TotpRepository {
    record TotpState(byte[] activeSecret, byte[] pendingSecret, Instant pendingExpiresAt, Instant lockedUntil,
                     String setupCodeHash, Instant setupCodeExpiresAt) {
        public TotpState(byte[] activeSecret, byte[] pendingSecret, Instant pendingExpiresAt) {
            this(activeSecret, pendingSecret, pendingExpiresAt, null, null, null);
        }
    }

    Optional<TotpState> findByUserId(Long userId);

    boolean savePendingSecret(Long userId, byte[] activeSecret, Long authorizedStep,
                              byte[] pendingSecret, Instant expiresAt);

    boolean enable(Long userId, byte[] pendingSecret, long matchedStep, Instant now);
    /** Stores the step of an accepted login code and clears the failed-attempt counter. */
    boolean recordUsedStep(Long userId, byte[] activeSecret, long step);

    /**
     * Counts a rejected login code. The attempt that reaches {@code maxAttempts} locks TOTP logins until
     * {@code lockUntil} and restarts the counter. Returns true when this attempt engaged the lock.
     */
    boolean recordFailedAttempt(Long userId, int maxAttempts, Instant lockUntil);
}
