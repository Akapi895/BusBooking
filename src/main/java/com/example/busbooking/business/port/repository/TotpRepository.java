package com.example.busbooking.business.port.repository;

import java.time.Instant;
import java.util.Optional;

public interface TotpRepository {
    record TotpState(byte[] activeSecret, byte[] pendingSecret, Instant pendingExpiresAt) { }

    Optional<TotpState> findByUserId(Long userId);

    boolean savePendingSecret(Long userId, byte[] activeSecret, Long authorizedStep,
                              byte[] pendingSecret, Instant expiresAt);

    boolean enable(Long userId, byte[] pendingSecret, long matchedStep, Instant now);
    boolean recordUsedStep(Long userId, byte[] activeSecret, long step);
    boolean disable(Long userId, byte[] activeSecret, long step);
}
