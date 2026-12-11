package com.example.busbooking.business.port.repository;

import java.util.Optional;

public interface TotpRepository {
    record TotpState(byte[] encryptedSecret, boolean enabled, Long lastStep) { }

    Optional<TotpState> findByUserId(Long userId);

    boolean savePendingSecret(Long userId, byte[] encryptedSecret);

    boolean enable(Long userId, byte[] expectedSecret, long matchedStep);

    boolean recordUsedStep(Long userId, long step);

    void disable(Long userId);
}
